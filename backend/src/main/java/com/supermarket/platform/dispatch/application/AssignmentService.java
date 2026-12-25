package com.supermarket.platform.dispatch.application;

import com.supermarket.platform.audit.application.AuditService;
import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.dispatch.application.DispatchViews.Candidate;
import com.supermarket.platform.dispatch.domain.DeliveryAssignment;
import com.supermarket.platform.dispatch.domain.DeliveryAssignment.Method;
import com.supermarket.platform.dispatch.domain.DeliveryAssignment.Status;
import com.supermarket.platform.dispatch.domain.DeliveryAssignmentRepository;
import com.supermarket.platform.dispatch.domain.DeliveryPartner;
import com.supermarket.platform.dispatch.domain.DeliveryPartnerRepository;
import com.supermarket.platform.dispatch.domain.DispatchSettings;
import com.supermarket.platform.media.ImageStore;
import com.supermarket.platform.notification.application.NotificationService;
import com.supermarket.platform.notification.application.NotificationService.Category;
import com.supermarket.platform.order.application.FulfilmentService;
import com.supermarket.platform.order.domain.CustomerOrder;
import com.supermarket.platform.order.domain.CustomerOrder.PaymentStatus;
import com.supermarket.platform.order.domain.CustomerOrderRepository;
import com.supermarket.platform.order.domain.OrderStatus;
import com.supermarket.platform.payment.domain.Payment;
import com.supermarket.platform.store.application.StoreService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Hands orders to delivery partners and follows them to the door. Everything here locks the order first and the partner second,
 * so two people can never hold the same order and two changes never wait for each other.
 *
 * <p>An offer leaves the order READY_FOR_DISPATCH. From accepting it on, the order's own status says how far the delivery is.
 * {@link DeliveryFollower} ends an assignment when its order is done, whoever reported that.
 */
@Service
public class AssignmentService {

    /** What a partner can report. */
    public enum Step { PICKED_UP, OUT_FOR_DELIVERY, ARRIVING_SOON, DELIVERED, DELIVERY_FAILED }

    static final int MAX_CODE_ATTEMPTS = 5;
    static final Set<Status> LIVE = EnumSet.of(Status.OFFERED, Status.ACCEPTED);
    static final Set<OrderStatus> ON_THE_ROAD = EnumSet.of(OrderStatus.OUT_FOR_DELIVERY, OrderStatus.ARRIVING_SOON);
    private static final Set<Status> DONE_BY_PARTNER = EnumSet.of(Status.ACCEPTED, Status.COMPLETED, Status.FAILED);
    private static final Set<OrderStatus> WITH_A_PARTNER = EnumSet.of(OrderStatus.DELIVERY_ASSIGNED, OrderStatus.PICKED_UP,
            OrderStatus.OUT_FOR_DELIVERY, OrderStatus.ARRIVING_SOON, OrderStatus.DELIVERY_FAILED);
    private static final int PHOTO_EDGE = 1600;

    private final DeliveryAssignmentRepository assignments;
    private final DeliveryPartnerRepository partners;
    private final CustomerOrderRepository orders;
    private final FulfilmentService fulfilment;
    private final Allocator allocator;
    private final DispatchSettingsService settings;
    private final StoreService stores;
    private final DeliveryCodes codes;
    private final NotificationService notifications;
    private final ImageStore images;
    private final AuditService audit;
    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;
    private final Clock clock;

    AssignmentService(DeliveryAssignmentRepository assignments, DeliveryPartnerRepository partners, CustomerOrderRepository orders,
                      FulfilmentService fulfilment, Allocator allocator, DispatchSettingsService settings, StoreService stores,
                      DeliveryCodes codes, NotificationService notifications, ImageStore images, AuditService audit, JdbcClient jdbc,
                      TransactionTemplate transaction, Clock clock) {
        this.assignments = assignments;
        this.partners = partners;
        this.orders = orders;
        this.fulfilment = fulfilment;
        this.allocator = allocator;
        this.settings = settings;
        this.stores = stores;
        this.codes = codes;
        this.notifications = notifications;
        this.images = images;
        this.audit = audit;
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.clock = clock;
    }

    // ---- The store ----

    /** Everyone who could take an order, the best first. */
    @Transactional(readOnly = true)
    public List<Candidate> candidates(UUID orderId) {
        return allocator.candidates(orders.findById(orderId).orElseThrow(AssignmentService::noOrder));
    }

    /**
     * Offers an order on behalf of staff, taking it from whoever has it now.
     *
     * @param partnerId null picks the best one. A chosen partner may be over their limit or outside their zone
     * @return the id of the new assignment
     */
    @Transactional
    public UUID assign(UUID orderId, UUID partnerId) {
        CustomerOrder order = lockOrder(orderId);
        if (order.getStatus() != OrderStatus.READY_FOR_DISPATCH && !WITH_A_PARTNER.contains(order.getStatus())) {
            throw ApiException.conflict("NOT_READY_FOR_DISPATCH", "This order is not ready to be delivered.");
        }
        Optional<DeliveryAssignment> current = assignments.findLive(orderId);
        if (partnerId != null && current.filter(live -> live.getPartnerId().equals(partnerId)).isPresent()) {
            throw ApiException.conflict("ALREADY_ASSIGNED", "This partner already has the order.");
        }
        UUID chosen = partnerId != null ? partnerId : allocator.best(order).map(Candidate::partnerId)
                .orElseThrow(() -> ApiException.conflict("NO_PARTNER_AVAILABLE", "Nobody can take this order right now."));
        DeliveryPartner partner = partners.lock(chosen).orElseThrow(() -> ApiException.notFound("Delivery partner not found."));
        if (allocator.candidate(order, chosen).filter(Candidate::canBeAsked).isEmpty()) {
            throw ApiException.conflict("PARTNER_UNAVAILABLE", "This partner is not on duty.");
        }
        boolean moved = current.isPresent() || order.getStatus() != OrderStatus.READY_FOR_DISPATCH;
        current.ifPresent(live -> takeBack(order, live));
        if (order.getStatus() != OrderStatus.READY_FOR_DISPATCH) {
            fulfilment.reportDelivery(orderId, OrderStatus.READY_FOR_DISPATCH, null, false);
        }
        UUID id = offer(order, partner, moved ? Method.REASSIGNMENT : Method.MANUAL, null);
        audit.success("DELIVERY_ASSIGNED", "ORDER", orderId, Map.of("number", order.getOrderNumber(), "partner", partner.getPartnerCode()));
        return id;
    }

    /** Offers a waiting order to the best partner. Returns false when nobody can take it, or when it is no longer waiting. */
    @Transactional
    public boolean offerAutomatically(UUID orderId) {
        CustomerOrder order = lockOrder(orderId);
        if (order.getStatus() != OrderStatus.READY_FOR_DISPATCH || assignments.findLive(orderId).isPresent()) {
            return false;
        }
        Optional<Candidate> best = allocator.best(order);
        if (best.isEmpty()) {
            return false;
        }
        DeliveryPartner partner = partners.lock(best.get().partnerId()).orElseThrow();
        // Another order may have reached them before we held the lock.
        if (allocator.candidate(order, partner.getId()).filter(candidate -> candidate.obstacles().isEmpty()).isEmpty()) {
            return false;
        }
        offer(order, partner, Method.AUTOMATIC, clock.instant().plusSeconds(settings.current().getOfferSeconds()));
        return true;
    }

    @Transactional
    public void expireOffer(UUID orderId) {
        lockOrder(orderId);
        Instant now = clock.instant();
        assignments.findLive(orderId).filter(live -> live.isExpired(now)).ifPresent(live -> live.end(Status.EXPIRED, now, "No answer"));
    }

    private UUID offer(CustomerOrder order, DeliveryPartner partner, Method method, Instant expiresAt) {
        DispatchSettings rules = settings.current();
        BigDecimal distance = Travel.rounded(Travel.roadKm(Allocator.placeOf(stores.current()), Allocator.destination(order)));
        var assignment = assignments.saveAndFlush(new DeliveryAssignment(order.getId(), partner.getId(), method, clock.instant(), expiresAt,
                distance, allocator.loadKg(order.getId()), rules.earningFor(distance)));
        notifications.notify(partner.getUserId(), Category.DELIVERY, "New delivery",
                "Order " + order.getOrderNumber() + (distance == null ? "" : ", about " + distance.stripTrailingZeros().toPlainString() + " km")
                        + ". Open the app to accept it.",
                Map.of("assignmentId", assignment.getId().toString(), "type", "OFFER"));
        return assignment.getId();
    }

    private void takeBack(CustomerOrder order, DeliveryAssignment live) {
        live.end(Status.REASSIGNED, clock.instant(), "Given to someone else");
        // The database allows one live assignment, so this one has to go before the next is added.
        assignments.saveAndFlush(live);
        tellPartner(live, "Order " + order.getOrderNumber() + " was given to someone else",
                live.getPickedUpAt() == null ? "You no longer need to collect it." : "Please hand the bags over, or bring them to the store.");
    }

    void tellPartner(DeliveryAssignment assignment, String title, String text) {
        partners.findById(assignment.getPartnerId()).ifPresent(partner -> notifications.notify(partner.getUserId(), Category.DELIVERY,
                title, text, Map.of("assignmentId", assignment.getId().toString(), "type", "CHANGED")));
    }

    // ---- The partner ----

    @Transactional
    public void accept(UUID userId, UUID id) {
        DeliveryAssignment assignment = lockMine(userId, id);
        if (assignment.getStatus() == Status.ACCEPTED) {
            return;
        }
        Instant now = clock.instant();
        if (assignment.getStatus() != Status.OFFERED || assignment.isExpired(now)) {
            throw ApiException.conflict("OFFER_GONE", "This delivery is no longer available.");
        }
        assignment.accept(now);
        fulfilment.reportDelivery(assignment.getOrderId(), OrderStatus.DELIVERY_ASSIGNED, null, false);
    }

    /** Only an offer can be declined. After accepting, the store has to give the order to someone else. */
    @Transactional
    public void reject(UUID userId, UUID id, String reason) {
        DeliveryAssignment assignment = lockMine(userId, id);
        if (assignment.getStatus() == Status.ACCEPTED) {
            throw ApiException.conflict("ALREADY_ACCEPTED", "You accepted this delivery. Call the store if you cannot do it.");
        }
        if (assignment.getStatus() == Status.OFFERED) {
            assignment.reject(clock.instant(), reason);
            audit.success("DELIVERY_REJECTED", "ORDER", assignment.getOrderId(), Map.of("assignment", id.toString()));
        }
    }

    /**
     * Repeating a step that was already recorded does nothing, because phones retry when a reply gets lost.
     *
     * @param reason        why a delivery failed
     * @param code          what the customer said at the door, for DELIVERED
     * @param cashCollected for DELIVERED, when there is something to pay
     */
    public void report(UUID userId, UUID id, Step step, String reason, String code, boolean cashCollected) {
        if (step == Step.DELIVERY_FAILED && (reason == null || reason.isBlank())) {
            throw ApiException.badRequest("REASON_REQUIRED", "Say why the order could not be delivered.");
        }
        if (step == Step.DELIVERED) {
            checkHandover(activePartner(userId), id, code, cashCollected);
        }
        transaction.executeWithoutResult(status -> take(userId, id, step, reason));
    }

    private void take(UUID userId, UUID id, Step step, String reason) {
        DeliveryAssignment assignment = lockMine(userId, id);
        CustomerOrder order = orders.findById(assignment.getOrderId()).orElseThrow();
        OrderStatus target = OrderStatus.valueOf(step.name());
        if (order.getStatus() == target && DONE_BY_PARTNER.contains(assignment.getStatus())) {
            return;
        }
        if (assignment.getStatus() != Status.ACCEPTED) {
            throw ApiException.conflict("ASSIGNMENT_ENDED", "This delivery is no longer yours.");
        }
        if (step == Step.OUT_FOR_DELIVERY && isOnTheRoad(assignment.getPartnerId())) {
            throw ApiException.conflict("FINISH_CURRENT_DELIVERY", "Finish the delivery you are on first.");
        }
        fulfilment.reportDelivery(order.getId(), target, step == Step.DELIVERY_FAILED ? reason.trim() : null, false);
        if (step == Step.DELIVERED) {
            jdbc.sql("""
                    insert into delivery_proof (assignment_id, proof_type, latitude, longitude, created_by)
                    select :assignment, 'OTP', last_latitude, last_longitude, user_id from delivery_partners where id = :partner""")
                    .param("assignment", id).param("partner", assignment.getPartnerId()).update();
        }
    }

    /** Runs before the change itself, so that a wrong code is counted even though the request fails. */
    private void checkHandover(UUID partnerId, UUID id, String code, boolean cashCollected) {
        DeliveryAssignment assignment = assignments.findById(id).filter(a -> a.getPartnerId().equals(partnerId))
                .orElseThrow(AssignmentService::noAssignment);
        CustomerOrder order = orders.findById(assignment.getOrderId()).orElseThrow();
        if (assignment.getStatus() != Status.ACCEPTED || !ON_THE_ROAD.contains(order.getStatus())) {
            return; // Refused, or found to be done already, by the change itself.
        }
        if (cashDue(order).signum() > 0 && !cashCollected) {
            throw ApiException.badRequest("CASH_NOT_CONFIRMED", "Collect ₹" + cashDue(order).toPlainString() + " and confirm it.");
        }
        if (code == null) {
            throw ApiException.badRequest("CODE_REQUIRED", "Ask the customer for the delivery code in their app.");
        }
        int counted = jdbc.sql("""
                update delivery_assignments set code_attempts = code_attempts + 1
                where id = :id and status = 'ACCEPTED' and code_attempts < :max""")
                .param("id", id).param("max", MAX_CODE_ATTEMPTS).update();
        if (counted == 0) {
            throw ApiException.conflict("CODE_LOCKED", "Too many wrong codes. Call the store to finish this delivery.");
        }
        if (!codes.matches(id, code)) {
            throw ApiException.badRequest("WRONG_CODE", "That is not the right code.");
        }
    }

    /** A picture of the bags at the door. A new one replaces the last. */
    @Transactional
    public void addPhoto(UUID userId, UUID id, byte[] photo) {
        DeliveryAssignment assignment = lockMine(userId, id);
        OrderStatus status = orders.findById(assignment.getOrderId()).orElseThrow().getStatus();
        if (assignment.getStatus() != Status.ACCEPTED || !ON_THE_ROAD.contains(status)) {
            throw ApiException.conflict("NOT_ON_THE_ROAD", "Add the photo while you are delivering this order.");
        }
        String key = images.savePrivate("deliveries/" + id, photo, PHOTO_EDGE);
        photoKey(id).ifPresent(images::delete);
        jdbc.sql("""
                insert into delivery_proof (assignment_id, proof_type, object_key, latitude, longitude, created_by)
                select :assignment, 'PHOTO', :key, last_latitude, last_longitude, user_id from delivery_partners where id = :partner
                on conflict (assignment_id, proof_type) do update set object_key = excluded.object_key, latitude = excluded.latitude,
                    longitude = excluded.longitude, captured_at = now()""")
                .param("assignment", id).param("key", key).param("partner", assignment.getPartnerId()).update();
    }

    Optional<String> photoKey(UUID assignmentId) {
        return jdbc.sql("select object_key from delivery_proof where assignment_id = :id and proof_type = 'PHOTO'")
                .param("id", assignmentId).query(String.class).optional();
    }

    // ---- Shared ----

    /**
     * Locks a partner and takes back what they have not collected yet, because they stop working.
     *
     * @return the locked partner, who has no live assignment any more
     */
    @Transactional(propagation = Propagation.MANDATORY)
    DeliveryPartner freeUp(UUID partnerId, String reason) {
        List<UUID> held = jdbc.sql("""
                select order_id from delivery_assignments where partner_id = :partner and status in ('OFFERED', 'ACCEPTED') order by order_id""")
                .param("partner", partnerId).query(UUID.class).list();
        held.forEach(this::lockOrder);
        DeliveryPartner partner = partners.lock(partnerId).orElseThrow(() -> ApiException.notFound("Delivery partner not found."));
        for (DeliveryAssignment live : assignments.findByPartnerIdAndStatusInOrderByOfferedAt(partnerId, LIVE)) {
            if (!held.contains(live.getOrderId())) {
                throw ApiException.conflict("CONCURRENT_UPDATE", "A new delivery just came in. Try again.");
            }
            if (live.getStatus() == Status.OFFERED) {
                live.reject(clock.instant(), reason);
            } else if (orders.findById(live.getOrderId()).orElseThrow().getStatus() == OrderStatus.DELIVERY_ASSIGNED) {
                live.end(Status.REASSIGNED, clock.instant(), reason);
                fulfilment.reportDelivery(live.getOrderId(), OrderStatus.READY_FOR_DISPATCH, null, false);
            } else {
                throw ApiException.conflict("GOODS_ON_BOARD", "There is an order on the way. Finish it, or have the store give it to someone else.");
            }
        }
        return partner;
    }

    UUID activePartner(UUID userId) {
        return partners.findActiveId(userId)
                .orElseThrow(() -> ApiException.forbidden("NOT_A_PARTNER", "Your delivery account is not active. Contact the store."));
    }

    /** What the customer still has to pay at the door. */
    static BigDecimal cashDue(CustomerOrder order) {
        return order.getPaymentMethod() == Payment.Method.COD && order.getPaymentStatus() == PaymentStatus.PENDING
                ? order.getGrandTotal() : BigDecimal.ZERO;
    }

    boolean isOnTheRoad(UUID partnerId) {
        return jdbc.sql("""
                select exists (select 1 from delivery_assignments a join customer_orders o on o.id = a.order_id
                where a.partner_id = :partner and a.status = 'ACCEPTED' and o.status in ('OUT_FOR_DELIVERY', 'ARRIVING_SOON'))""")
                .param("partner", partnerId).query(Boolean.class).single();
    }

    private DeliveryAssignment lockMine(UUID userId, UUID id) {
        UUID partnerId = activePartner(userId);
        lockOrder(assignments.findOrderId(id, partnerId).orElseThrow(AssignmentService::noAssignment));
        partners.lock(partnerId).orElseThrow();
        return assignments.findById(id).orElseThrow();
    }

    private CustomerOrder lockOrder(UUID id) {
        return orders.lock(id).orElseThrow(AssignmentService::noOrder);
    }

    static ApiException noAssignment() {
        return ApiException.notFound("Delivery not found.");
    }

    static ApiException noOrder() {
        return ApiException.notFound("Order not found.");
    }
}
