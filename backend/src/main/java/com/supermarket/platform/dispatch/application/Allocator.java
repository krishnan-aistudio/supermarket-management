package com.supermarket.platform.dispatch.application;

import com.supermarket.platform.common.config.BusinessDay;
import com.supermarket.platform.common.geo.GeoPoint;
import com.supermarket.platform.dispatch.application.DispatchViews.Candidate;
import com.supermarket.platform.dispatch.application.DispatchViews.Obstacle;
import com.supermarket.platform.dispatch.domain.VehicleType;
import com.supermarket.platform.order.domain.CustomerOrder;
import com.supermarket.platform.store.domain.Store;
import com.supermarket.platform.store.application.StoreService;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Finds who can bring an order to the customer soonest: the way to the store, the deliveries they already have, and the way to
 * the customer, at the speed of their vehicle.
 */
@Component
class Allocator {

    /** Someone who declined, or did not answer, is not asked again at once. */
    private static final Duration ASK_AGAIN_AFTER = Duration.ofMinutes(15);

    private final StoreService stores;
    private final BusinessDay businessDay;
    private final JdbcClient jdbc;
    private final Clock clock;

    Allocator(StoreService stores, BusinessDay businessDay, JdbcClient jdbc, Clock clock) {
        this.stores = stores;
        this.businessDay = businessDay;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    Optional<Candidate> best(CustomerOrder order) {
        return candidates(order).stream().filter(candidate -> candidate.obstacles().isEmpty()).findFirst();
    }

    Optional<Candidate> candidate(CustomerOrder order, UUID partnerId) {
        return find(order, partnerId).stream().findFirst();
    }

    /** Everyone who works for the store. Those who can take the order come first, the fastest at the top. */
    List<Candidate> candidates(CustomerOrder order) {
        return find(order, null).stream().filter(candidate -> !candidate.obstacles().contains(Obstacle.INACTIVE))
                .sorted(Comparator.comparing((Candidate candidate) -> candidate.obstacles().size())
                        .thenComparing(Candidate::estimatedMinutes).thenComparing(Candidate::partnerCode)).toList();
    }

    static GeoPoint placeOf(Store store) {
        return GeoPoint.of(store.getDetails().latitude(), store.getDetails().longitude());
    }

    static GeoPoint destination(CustomerOrder order) {
        return GeoPoint.of(order.getAddress().latitude(), order.getAddress().longitude());
    }

    /** What an order weighs, roughly: goods without a weight count as half a kilo. */
    BigDecimal loadKg(UUID orderId) {
        return jdbc.sql("""
                select coalesce(round(sum(coalesce(i.picked_quantity, i.quantity) * case
                    when v.weight_grams is not null then v.weight_grams / 1000.0
                    when v.unit in ('KG', 'LITRE') then v.unit_quantity
                    when v.unit in ('GRAM', 'ML') then v.unit_quantity / 1000
                    else 0.5 end), 2), 0)
                from order_items i join product_variants v on v.id = i.variant_id where i.order_id = :order""")
                .param("order", orderId).query(BigDecimal.class).single();
    }

    private List<Candidate> find(CustomerOrder order, UUID partnerId) {
        BigDecimal load = loadKg(order.getId());
        GeoPoint store = placeOf(stores.current());
        Double kmToDoor = Travel.roadKm(store, destination(order));
        LocalDate today = businessDay.today();
        return jdbc.sql("""
                select p.id, p.partner_code, u.full_name, p.status, p.on_duty, p.licence_expires_on, p.last_latitude, p.last_longitude,
                       p.max_active_deliveries, v.vehicle_type, v.capacity_kg, now_with.deliveries, now_with.load_kg,
                       exists (select 1 from delivery_partner_zones z where z.partner_id = p.id)
                           and not exists (select 1 from delivery_partner_zones z where z.partner_id = p.id and z.zone_id = :zone) as elsewhere,
                       exists (select 1 from delivery_assignments a where a.partner_id = p.id and a.status = 'OFFERED') as answering,
                       exists (select 1 from delivery_assignments a where a.partner_id = p.id and a.order_id = :order
                           and (a.ended_at is null or a.ended_at > :since)) as asked
                from delivery_partners p join users u on u.id = p.user_id
                left join delivery_vehicles v on v.partner_id = p.id and v.active
                cross join lateral (select count(*) as deliveries, coalesce(sum(a.load_kg), 0) as load_kg
                    from delivery_assignments a where a.partner_id = p.id and a.status = 'ACCEPTED') now_with
                where p.store_id = :store and (cast(:partner as uuid) is null or p.id = :partner)""")
                .param("zone", order.getDelivery().zoneId()).param("order", order.getId()).param("store", order.getStoreId())
                .param("partner", partnerId).param("since", Timestamp.from(clock.instant().minus(ASK_AGAIN_AFTER)))
                .query((rs, n) -> read(rs, load, store, kmToDoor, today)).list();
    }

    private static Candidate read(ResultSet rs, BigDecimal load, GeoPoint store, Double kmToDoor, LocalDate today) throws SQLException {
        String type = rs.getString("vehicle_type");
        VehicleType vehicle = type == null ? null : VehicleType.valueOf(type);
        int deliveries = rs.getInt("deliveries");
        List<Obstacle> obstacles = new ArrayList<>();
        if (!"ACTIVE".equals(rs.getString("status"))) {
            obstacles.add(Obstacle.INACTIVE);
        }
        if (!rs.getBoolean("on_duty")) {
            obstacles.add(Obstacle.OFF_DUTY);
        }
        if (vehicle == null) {
            obstacles.add(Obstacle.NO_VEHICLE);
        } else if (rs.getBigDecimal("load_kg").add(load).compareTo(rs.getBigDecimal("capacity_kg")) > 0) {
            obstacles.add(Obstacle.TOO_HEAVY);
        }
        if (rs.getObject("licence_expires_on", LocalDate.class).isBefore(today)) {
            obstacles.add(Obstacle.LICENCE_EXPIRED);
        }
        if (rs.getBoolean("elsewhere")) {
            obstacles.add(Obstacle.OTHER_ZONE);
        }
        if (deliveries >= rs.getInt("max_active_deliveries")) {
            obstacles.add(Obstacle.ENOUGH_DELIVERIES);
        }
        if (rs.getBoolean("answering")) {
            obstacles.add(Obstacle.ANSWERING_ANOTHER_OFFER);
        }
        if (rs.getBoolean("asked")) {
            obstacles.add(Obstacle.ALREADY_ASKED);
        }
        Double kmToStore = Travel.roadKm(GeoPoint.of(rs.getBigDecimal("last_latitude"), rs.getBigDecimal("last_longitude")), store);
        VehicleType pace = vehicle == null ? VehicleType.SCOOTER : vehicle;
        double minutes = Travel.PICKUP_MINUTES + deliveries * Travel.MINUTES_PER_DELIVERY
                + pace.minutesFor(kmToStore == null ? 0 : kmToStore) + pace.minutesFor(kmToDoor == null ? 0 : kmToDoor);
        return new Candidate(rs.getObject("id", UUID.class), rs.getString("partner_code"), rs.getString("full_name"), vehicle, deliveries,
                Travel.rounded(kmToStore), (int) Math.ceil(minutes), obstacles);
    }
}
