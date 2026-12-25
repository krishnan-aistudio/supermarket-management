package com.supermarket.platform.dispatch.application;

import com.supermarket.platform.audit.application.AuditService;
import com.supermarket.platform.common.config.BusinessDay;
import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.common.geo.GeoPoint;
import com.supermarket.platform.delivery.application.SlotService;
import com.supermarket.platform.dispatch.application.DispatchViews.DeliveryDay;
import com.supermarket.platform.dispatch.application.DispatchViews.DropOff;
import com.supermarket.platform.dispatch.application.DispatchViews.PartnerAssignment;
import com.supermarket.platform.dispatch.application.DispatchViews.PartnerProfile;
import com.supermarket.platform.dispatch.application.DispatchViews.PartnerView;
import com.supermarket.platform.dispatch.application.DispatchViews.PastDelivery;
import com.supermarket.platform.dispatch.application.DispatchViews.Performance;
import com.supermarket.platform.dispatch.application.DispatchViews.PickupPlace;
import com.supermarket.platform.dispatch.application.DispatchViews.RoutePoint;
import com.supermarket.platform.dispatch.application.DispatchViews.StaffAssignment;
import com.supermarket.platform.dispatch.application.DispatchViews.VehicleView;
import com.supermarket.platform.dispatch.domain.DeliveryAssignment;
import com.supermarket.platform.dispatch.domain.DeliveryAssignment.Status;
import com.supermarket.platform.dispatch.domain.DeliveryAssignmentRepository;
import com.supermarket.platform.dispatch.domain.DeliveryPartner;
import com.supermarket.platform.dispatch.domain.VehicleType;
import com.supermarket.platform.media.ImageStore;
import com.supermarket.platform.order.application.OrderViews.DeliveryTime;
import com.supermarket.platform.order.domain.CustomerOrder;
import com.supermarket.platform.order.domain.CustomerOrderRepository;
import com.supermarket.platform.order.domain.OrderStatus;
import com.supermarket.platform.store.application.StoreService;
import com.supermarket.platform.store.domain.Store;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Everything partners and staff read about deliveries. */
@Service
public class DispatchQueries {

    private static final String PARTNERS = """
            select p.*, u.full_name, u.phone, v.vehicle_type, v.registration_number, v.capacity_kg,
                   (select count(*) from delivery_assignments a where a.partner_id = p.id and a.status = 'ACCEPTED') as deliveries,
                   array(select z.zone_id::text from delivery_partner_zones z where z.partner_id = p.id order by 1) as zones
            from delivery_partners p join users u on u.id = p.user_id
            left join delivery_vehicles v on v.partner_id = p.id and v.active
            """;

    private final DeliveryAssignmentRepository assignments;
    private final CustomerOrderRepository orders;
    private final AssignmentService service;
    private final LocationService locations;
    private final DispatchSettingsService settings;
    private final StoreService stores;
    private final SlotService slots;
    private final ImageStore images;
    private final AuditService audit;
    private final BusinessDay businessDay;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final ZoneId zone;

    DispatchQueries(DeliveryAssignmentRepository assignments, CustomerOrderRepository orders, AssignmentService service,
                    LocationService locations, DispatchSettingsService settings, StoreService stores, SlotService slots, ImageStore images,
                    AuditService audit, BusinessDay businessDay, JdbcClient jdbc, Clock clock, @Value("${app.time-zone}") ZoneId zone) {
        this.assignments = assignments;
        this.orders = orders;
        this.service = service;
        this.locations = locations;
        this.settings = settings;
        this.stores = stores;
        this.slots = slots;
        this.images = images;
        this.audit = audit;
        this.businessDay = businessDay;
        this.jdbc = jdbc;
        this.clock = clock;
        this.zone = zone;
    }

    // ---- For the partner ----

    @Transactional(readOnly = true)
    public PartnerProfile profile(UUID userId) {
        PartnerView me = partner(service.activePartner(userId));
        return new PartnerProfile(me.id(), me.code(), me.name(), me.photo(), me.onDuty(), me.vehicle(), me.licenceExpiresOn(),
                me.maxActiveDeliveries(), settings.current().hasEarnings(), locations.needsPosition(me.id()));
    }

    /** Offers to answer and orders to deliver, the oldest first. */
    @Transactional(readOnly = true)
    public List<PartnerAssignment> current(UUID userId) {
        Instant now = clock.instant();
        return assignments.findByPartnerIdAndStatusInOrderByOfferedAt(service.activePartner(userId), AssignmentService.LIVE).stream()
                .filter(live -> !live.isExpired(now)).map(this::forPartner).toList();
    }

    @Transactional(readOnly = true)
    public PartnerAssignment one(UUID userId, UUID id) {
        UUID partnerId = service.activePartner(userId);
        return assignments.findById(id).filter(a -> a.getPartnerId().equals(partnerId)).map(this::forPartner)
                .orElseThrow(AssignmentService::noAssignment);
    }

    /** @param day null means today */
    @Transactional(readOnly = true)
    public DeliveryDay day(UUID userId, LocalDate day) {
        LocalDate date = day == null ? businessDay.today() : day;
        List<PastDelivery> done = jdbc.sql("""
                select a.id, a.status, a.ended_at, a.end_reason, a.earning_amount, o.order_number, o.city, o.pincode,
                       case when a.status = 'COMPLETED' and o.payment_method = 'COD' then o.grand_total else 0 end as cash
                from delivery_assignments a join customer_orders o on o.id = a.order_id
                where a.partner_id = :partner and a.status in ('COMPLETED', 'FAILED') and a.ended_at >= :from and a.ended_at < :to
                order by a.ended_at desc""")
                .param("partner", service.activePartner(userId)).param("from", startOf(date)).param("to", startOf(date.plusDays(1)))
                .query((rs, n) -> {
                    Status status = Status.valueOf(rs.getString("status"));
                    return new PastDelivery(rs.getObject("id", UUID.class), rs.getString("order_number"),
                            area(rs.getString("city"), rs.getString("pincode")), status, rs.getTimestamp("ended_at").toInstant(),
                            rs.getString("end_reason"), status == Status.COMPLETED ? rs.getBigDecimal("earning_amount") : null,
                            rs.getBigDecimal("cash"));
                }).list();
        List<BigDecimal> earned = done.stream().map(PastDelivery::earning).filter(Objects::nonNull).toList();
        int completed = (int) done.stream().filter(one -> one.status() == Status.COMPLETED).count();
        return new DeliveryDay(date, completed, done.size() - completed,
                earned.isEmpty() && !settings.current().hasEarnings() ? null : sum(earned.stream()),
                sum(done.stream().map(PastDelivery::cashCollected)), done);
    }

    private PartnerAssignment forPartner(DeliveryAssignment assignment) {
        CustomerOrder order = orders.findById(assignment.getOrderId()).orElseThrow();
        CustomerOrder.Address a = order.getAddress();
        CustomerOrder.Delivery d = order.getDelivery();
        var slot = d.slotId() == null ? null : slots.slot(d.slotId());
        Store store = stores.current();
        Store.Details s = store.getDetails();
        // Who the customer is stays private until someone has promised to go there, and again afterwards.
        DropOff customer = assignment.getStatus() != Status.ACCEPTED ? null
                : new DropOff(a.recipientName(), a.recipientPhone(), join(a.line1(), a.line2(), a.city() + " " + a.pincode()), a.landmark(),
                        a.deliveryInstructions(), Allocator.destination(order));
        return new PartnerAssignment(assignment.getId(), order.getId(), order.getOrderNumber(), assignment.getStatus(), order.getStatus(),
                assignment.getStatus() == Status.OFFERED ? assignment.getOfferExpiresAt() : null, area(a.city(), a.pincode()),
                assignment.getDistanceKm(), order.getItems().size(), assignment.getLoadKg(), AssignmentService.cashDue(order),
                assignment.getEarningAmount(),
                new DeliveryTime(d.type(), d.date(), slot == null ? null : slot.startsAt(), slot == null ? null : slot.endsAt()),
                new PickupPlace(s.name(), s.phone(), join(s.addressLine1(), s.addressLine2(), s.city() + " " + s.pincode()), Allocator.placeOf(store)),
                customer, service.photoKey(assignment.getId()).isPresent(), assignment.getCodeAttempts() >= AssignmentService.MAX_CODE_ATTEMPTS);
    }

    // ---- For staff ----

    @Transactional(readOnly = true)
    public Page<PartnerView> partners(DeliveryPartner.Status status, Boolean onDuty, String text, Pageable page) {
        String pattern = text == null || text.isBlank() ? null
                : "%" + text.trim().toLowerCase(Locale.ROOT).replaceAll("([\\\\%_])", "\\\\$1") + "%";
        String where = """
                where (cast(:status as text) is null or p.status = :status) and (cast(:duty as boolean) is null or p.on_duty = :duty)
                  and (cast(:text as text) is null or lower(u.full_name) like :text or u.phone like :text or lower(p.partner_code) like :text)
                """;
        String statusName = status == null ? null : status.name();
        long total = jdbc.sql("select count(*) from delivery_partners p join users u on u.id = p.user_id " + where)
                .param("status", statusName).param("duty", onDuty).param("text", pattern).query(Long.class).single();
        List<PartnerView> found = jdbc.sql(PARTNERS + where + "order by p.partner_code limit :size offset :start")
                .param("status", statusName).param("duty", onDuty).param("text", pattern).param("size", page.getPageSize())
                .param("start", page.getOffset()).query((rs, n) -> partner(rs)).list();
        return new PageImpl<>(found, page, total);
    }

    @Transactional(readOnly = true)
    public PartnerView partner(UUID id) {
        return jdbc.sql(PARTNERS + "where p.id = :id").param("id", id).query((rs, n) -> partner(rs)).optional()
                .orElseThrow(PartnerService::unknown);
    }

    /** Counts what was offered from {@code from} up to and including {@code to}. */
    @Transactional(readOnly = true)
    public Performance performance(UUID partnerId, LocalDate from, LocalDate to) {
        partner(partnerId);
        return jdbc.sql("""
                select count(*) as offered, count(*) filter (where a.responded_at is not null and a.status <> 'REJECTED') as accepted,
                       count(*) filter (where a.status = 'REJECTED') as rejected, count(*) filter (where a.status = 'EXPIRED') as expired,
                       count(*) filter (where a.status = 'COMPLETED') as completed, count(*) filter (where a.status = 'FAILED') as failed,
                       count(*) filter (where a.status in ('OFFERED', 'ACCEPTED')) as pending,
                       round(extract(epoch from avg(a.ended_at - a.picked_up_at) filter (where a.status = 'COMPLETED')) / 60)::int as minutes,
                       coalesce(sum(a.distance_km) filter (where a.status = 'COMPLETED'), 0) as km,
                       sum(a.earning_amount) filter (where a.status = 'COMPLETED') as earnings,
                       coalesce(sum(o.grand_total) filter (where a.status = 'COMPLETED' and o.payment_method = 'COD'), 0) as cash
                from delivery_assignments a join customer_orders o on o.id = a.order_id
                where a.partner_id = :partner and a.offered_at >= :from and a.offered_at < :to""")
                .param("partner", partnerId).param("from", startOf(from)).param("to", startOf(to.plusDays(1)))
                .query((rs, n) -> new Performance(rs.getInt("offered"), rs.getInt("accepted"), rs.getInt("rejected"), rs.getInt("expired"),
                        rs.getInt("completed"), rs.getInt("failed"), rs.getInt("pending"), rs.getObject("minutes", Integer.class),
                        rs.getBigDecimal("km"), rs.getBigDecimal("earnings"), rs.getBigDecimal("cash"))).single();
    }

    @Transactional(readOnly = true)
    public Page<StaffAssignment> assignments(Status status, UUID partnerId, UUID orderId, Pageable page) {
        Page<DeliveryAssignment> found = assignments.search(status, partnerId, orderId, page);
        return new PageImpl<>(forStaff(found.getContent()), page, found.getTotalElements());
    }

    @Transactional(readOnly = true)
    public StaffAssignment assignment(UUID id) {
        return forStaff(List.of(assignments.findById(id).orElseThrow(AssignmentService::noAssignment))).getFirst();
    }

    /** Where a partner drove shows where customers live, so each look is on record. */
    @Transactional
    public List<RoutePoint> route(UUID assignmentId) {
        assignment(assignmentId);
        audit.success("DELIVERY_ROUTE_VIEWED", "DELIVERY_ASSIGNMENT", assignmentId, Map.of());
        return jdbc.sql("select latitude, longitude, recorded_at from delivery_location_history where assignment_id = :id order by recorded_at")
                .param("id", assignmentId).query((rs, n) -> new RoutePoint(rs.getDouble("latitude"), rs.getDouble("longitude"),
                        rs.getTimestamp("recorded_at").toInstant())).list();
    }

    @Transactional
    public byte[] photo(UUID assignmentId) {
        String key = service.photoKey(assignmentId).orElseThrow(() -> ApiException.notFound("There is no photo of this delivery."));
        audit.success("DELIVERY_PHOTO_VIEWED", "DELIVERY_ASSIGNMENT", assignmentId, Map.of());
        return images.read(key);
    }

    private List<StaffAssignment> forStaff(List<DeliveryAssignment> found) {
        if (found.isEmpty()) {
            return List.of();
        }
        record Names(String orderNumber, OrderStatus orderStatus, String partnerCode, String partnerName, boolean photo, boolean code) {
        }
        Map<UUID, Names> names = jdbc.sql("""
                select a.id, o.order_number, o.status, p.partner_code, u.full_name,
                       exists (select 1 from delivery_proof f where f.assignment_id = a.id and f.proof_type = 'PHOTO') as photo,
                       exists (select 1 from delivery_proof f where f.assignment_id = a.id and f.proof_type = 'OTP') as code
                from delivery_assignments a join customer_orders o on o.id = a.order_id join delivery_partners p on p.id = a.partner_id
                join users u on u.id = p.user_id where a.id in (:ids)""")
                .param("ids", found.stream().map(DeliveryAssignment::getId).toList())
                .query((rs, n) -> Map.entry(rs.getObject("id", UUID.class), new Names(rs.getString("order_number"),
                        OrderStatus.valueOf(rs.getString("status")), rs.getString("partner_code"), rs.getString("full_name"),
                        rs.getBoolean("photo"), rs.getBoolean("code"))))
                .list().stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        return found.stream().map(a -> {
            Names name = names.get(a.getId());
            return new StaffAssignment(a.getId(), a.getOrderId(), name.orderNumber(), name.orderStatus(), a.getPartnerId(), name.partnerCode(),
                    name.partnerName(), a.getAssignmentMethod(), a.getStatus(), a.getOfferedAt(), a.getOfferExpiresAt(), a.getRespondedAt(),
                    a.getPickedUpAt(), a.getEndedAt(), a.getEndReason(), a.getDistanceKm(), a.getLoadKg(), a.getEarningAmount(),
                    name.photo(), name.code());
        }).toList();
    }

    private PartnerView partner(ResultSet rs) throws SQLException {
        String vehicle = rs.getString("vehicle_type");
        Timestamp seen = rs.getTimestamp("last_location_at");
        return new PartnerView(rs.getObject("id", UUID.class), rs.getString("partner_code"), rs.getString("full_name"), rs.getString("phone"),
                images.urls(rs.getString("photo_key")), DeliveryPartner.Status.valueOf(rs.getString("status")), rs.getBoolean("on_duty"),
                rs.getString("licence_number"), rs.getObject("licence_expires_on", LocalDate.class), rs.getString("licence_document_key") != null,
                vehicle == null ? null : new VehicleView(VehicleType.valueOf(vehicle), rs.getString("registration_number"), rs.getBigDecimal("capacity_kg")),
                rs.getInt("max_active_deliveries"),
                Arrays.stream((String[]) rs.getArray("zones").getArray()).map(UUID::fromString).toList(), rs.getInt("deliveries"),
                GeoPoint.of(rs.getBigDecimal("last_latitude"), rs.getBigDecimal("last_longitude")), seen == null ? null : seen.toInstant(),
                rs.getTimestamp("created_at").toInstant());
    }

    private Timestamp startOf(LocalDate day) {
        return Timestamp.from(day.atStartOfDay(zone).toInstant());
    }

    private static String area(String city, String pincode) {
        return city + " " + pincode;
    }

    private static String join(String... parts) {
        return Stream.of(parts).filter(part -> part != null && !part.isBlank()).collect(Collectors.joining(", "));
    }

    private static BigDecimal sum(Stream<BigDecimal> amounts) {
        return amounts.reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
