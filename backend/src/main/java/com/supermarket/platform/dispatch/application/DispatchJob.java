package com.supermarket.platform.dispatch.application;

import com.supermarket.platform.dispatch.domain.DeliveryAssignmentRepository;
import com.supermarket.platform.store.application.StoreService;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Takes back offers nobody answered, and offers waiting orders. Safe to run on several instances: the order's lock decides. */
@Component
public class DispatchJob {

    private static final Logger log = LoggerFactory.getLogger(DispatchJob.class);

    private final AssignmentService service;
    private final DeliveryAssignmentRepository assignments;
    private final DispatchSettingsService settings;
    private final StoreService stores;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final String timeZone;
    private final Duration slotLead;
    private final Duration keepRoutes;

    DispatchJob(AssignmentService service, DeliveryAssignmentRepository assignments, DispatchSettingsService settings, StoreService stores,
                JdbcClient jdbc, Clock clock, @Value("${app.time-zone}") String timeZone, @Value("${app.dispatch.slot-lead}") Duration slotLead,
                @Value("${app.dispatch.route-days}") int routeDays) {
        this.service = service;
        this.assignments = assignments;
        this.settings = settings;
        this.stores = stores;
        this.jdbc = jdbc;
        this.clock = clock;
        this.timeZone = timeZone;
        this.slotLead = slotLead;
        this.keepRoutes = Duration.ofDays(routeDays);
    }

    @Scheduled(fixedDelayString = "${app.dispatch.check-every}", initialDelayString = "${app.dispatch.check-every}")
    public void dispatch() {
        for (UUID order : assignments.findOrdersWithExpiredOffer(clock.instant())) {
            attempt(order, () -> service.expireOffer(order));
        }
        if (stores.find().isPresent() && settings.current().isAutomatic()) {
            for (UUID order : waiting()) {
                attempt(order, () -> service.offerAutomatically(order));
            }
        }
    }

    /** Customers trust us with where they live, so old routes are not kept. */
    @Scheduled(cron = "${app.dispatch.route-cleanup-cron}", zone = "${app.time-zone}")
    public void deleteOldRoutes() {
        int deleted = jdbc.sql("delete from delivery_location_history where received_at < :before")
                .param("before", Timestamp.from(clock.instant().minus(keepRoutes))).update();
        log.info("Deleted {} old delivery positions", deleted);
    }

    /** Express orders at once, the others when their slot comes near. */
    private List<UUID> waiting() {
        Instant now = clock.instant();
        return jdbc.sql("""
                select o.id from customer_orders o left join delivery_slots s on s.id = o.delivery_slot_id
                where o.status = 'READY_FOR_DISPATCH'
                  and (s.id is null or (o.delivery_date + s.starts_at) at time zone :zone <= :until)
                  and not exists (select 1 from delivery_assignments a where a.order_id = o.id and a.status in ('OFFERED', 'ACCEPTED'))
                order by (o.delivery_date + s.starts_at) nulls first, o.created_at limit 200""")
                .param("zone", timeZone).param("until", Timestamp.from(now.plus(slotLead))).query(UUID.class).list();
    }

    /** One order that goes wrong must not stop the others. */
    private static void attempt(UUID order, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException e) {
            log.warn("Could not dispatch order {}: {}", order, e.toString());
        }
    }
}
