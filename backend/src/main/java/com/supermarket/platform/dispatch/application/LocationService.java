package com.supermarket.platform.dispatch.application;

import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.common.geo.GeoPoint;
import com.supermarket.platform.common.ratelimit.RateLimiter;
import com.supermarket.platform.order.application.FulfilmentService;
import com.supermarket.platform.order.domain.CustomerOrder;
import com.supermarket.platform.order.domain.CustomerOrderRepository;
import com.supermarket.platform.order.domain.OrderStatus;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Where partners are. A route is recorded only while someone has an accepted delivery. Going off duty erases the latest
 * position, and {@link DispatchJob} deletes old routes.
 */
@Service
public class LocationService {

    /** What a phone measured. All but the place may be null. */
    public record Fix(BigDecimal latitude, BigDecimal longitude, BigDecimal accuracyMetres, BigDecimal speedMps, BigDecimal headingDegrees,
                      Instant recordedAt) {
    }

    private record Held(UUID assignmentId, UUID orderId, OrderStatus orderStatus) {
    }

    private static final Logger log = LoggerFactory.getLogger(LocationService.class);
    private static final int MAX_PER_MINUTE = 60;
    /** Worse than this, a position misleads more than it helps. */
    private static final BigDecimal WORST_ACCURACY = new BigDecimal(500);
    private static final Duration OLDEST = Duration.ofMinutes(10);
    /** From here on the customer is told that their order is about to arrive. */
    private static final double ARRIVING_KM = 0.5;

    private final AssignmentService assignments;
    private final CustomerOrderRepository orders;
    private final FulfilmentService fulfilment;
    private final TrackingSignals signals;
    private final RateLimiter limiter;
    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;
    private final Clock clock;

    LocationService(AssignmentService assignments, CustomerOrderRepository orders, FulfilmentService fulfilment, TrackingSignals signals,
                    RateLimiter limiter, JdbcClient jdbc, TransactionTemplate transaction, Clock clock) {
        this.assignments = assignments;
        this.orders = orders;
        this.fulfilment = fulfilment;
        this.signals = signals;
        this.limiter = limiter;
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.clock = clock;
    }

    /** @return whether to go on sending positions. False means there is nothing to deliver, so the phone must stop */
    public boolean report(UUID userId, Fix fix) {
        UUID partnerId = assignments.activePartner(userId);
        limiter.check("delivery-location:" + partnerId, MAX_PER_MINUTE, Duration.ofMinutes(1));
        List<Held> held = held(partnerId);
        boolean precise = fix.accuracyMetres() == null || fix.accuracyMetres().compareTo(WORST_ACCURACY) <= 0;
        Instant now = clock.instant();
        // A phone's clock can be wrong, but not ahead of ours.
        Instant at = fix.recordedAt() == null || fix.recordedAt().isAfter(now) ? now : fix.recordedAt();
        if (precise && at.isAfter(now.minus(OLDEST))) {
            Boolean stored = transaction.execute(status -> store(partnerId, held, fix, at));
            if (Boolean.TRUE.equals(stored)) {
                noticeArrival(held, new GeoPoint(fix.latitude().doubleValue(), fix.longitude().doubleValue()));
                held.forEach(one -> signals.changed(one.orderId()));
            }
        }
        if (held.isEmpty() && !isOnDuty(partnerId)) {
            throw ApiException.conflict("OFF_DUTY", "You are off duty, so your position is not needed.");
        }
        return !held.isEmpty();
    }

    boolean needsPosition(UUID partnerId) {
        return !held(partnerId).isEmpty();
    }

    /** Joins the caller's transaction, which holds the partner. */
    void startAt(UUID partnerId, GeoPoint place) {
        jdbc.sql("update delivery_partners set last_latitude = :lat, last_longitude = :lon, last_location_at = :at where id = :id")
                .param("lat", place.latitude()).param("lon", place.longitude()).param("at", Timestamp.from(clock.instant()))
                .param("id", partnerId).update();
    }

    void forget(UUID partnerId) {
        jdbc.sql("update delivery_partners set last_latitude = null, last_longitude = null, last_location_at = null where id = :id")
                .param("id", partnerId).update();
    }

    /** False when a newer position is there already, or when the partner is off duty. */
    private boolean store(UUID partnerId, List<Held> held, Fix fix, Instant at) {
        int changed = jdbc.sql("""
                update delivery_partners set last_latitude = :lat, last_longitude = :lon, last_location_at = :at
                where id = :id and on_duty and (last_location_at is null or last_location_at < :at)""")
                .param("lat", fix.latitude()).param("lon", fix.longitude()).param("at", Timestamp.from(at)).param("id", partnerId).update();
        if (changed == 1 && !held.isEmpty()) {
            jdbc.sql("""
                    insert into delivery_location_history (partner_id, assignment_id, latitude, longitude, accuracy_metres, speed_mps,
                        heading_degrees, recorded_at)
                    values (:partner, :assignment, :lat, :lon, :accuracy, :speed, :heading, :at)""")
                    .param("partner", partnerId).param("assignment", held.getFirst().assignmentId()).param("lat", fix.latitude())
                    .param("lon", fix.longitude()).param("accuracy", fix.accuracyMetres()).param("speed", fix.speedMps())
                    .param("heading", fix.headingDegrees()).param("at", Timestamp.from(at)).update();
        }
        return changed == 1;
    }

    /** In a transaction of its own, because it locks the order, which has to come before the partner. */
    private void noticeArrival(List<Held> held, GeoPoint position) {
        held.stream().filter(one -> one.orderStatus() == OrderStatus.OUT_FOR_DELIVERY).findFirst().ifPresent(current -> {
            GeoPoint door = orders.findById(current.orderId()).map(Allocator::destination).orElse(null);
            if (door == null || position.kmTo(door) > ARRIVING_KM) {
                return;
            }
            try {
                transaction.executeWithoutResult(status -> {
                    CustomerOrder order = orders.lock(current.orderId()).orElseThrow();
                    if (order.getStatus() == OrderStatus.OUT_FOR_DELIVERY) {
                        fulfilment.reportDelivery(order.getId(), OrderStatus.ARRIVING_SOON, null, false);
                    }
                });
            } catch (RuntimeException e) {
                // The next position tries again.
                log.warn("Could not mark order {} as arriving: {}", current.orderId(), e.toString());
            }
        });
    }

    /** What the partner is carrying or about to collect. The one they are driving to comes first. */
    private List<Held> held(UUID partnerId) {
        return jdbc.sql("""
                select a.id, a.order_id, o.status from delivery_assignments a join customer_orders o on o.id = a.order_id
                where a.partner_id = :partner and a.status = 'ACCEPTED'
                order by o.status in ('OUT_FOR_DELIVERY', 'ARRIVING_SOON') desc, a.responded_at""")
                .param("partner", partnerId)
                .query((rs, n) -> new Held(rs.getObject("id", UUID.class), rs.getObject("order_id", UUID.class),
                        OrderStatus.valueOf(rs.getString("status")))).list();
    }

    private boolean isOnDuty(UUID partnerId) {
        return jdbc.sql("select on_duty from delivery_partners where id = :id").param("id", partnerId).query(Boolean.class).single();
    }
}
