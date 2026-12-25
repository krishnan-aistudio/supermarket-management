package com.supermarket.platform.dispatch.application;

import com.supermarket.platform.common.geo.GeoPoint;
import com.supermarket.platform.dispatch.application.DispatchViews.Courier;
import com.supermarket.platform.dispatch.application.DispatchViews.TrackingView;
import com.supermarket.platform.dispatch.domain.DeliveryAssignment;
import com.supermarket.platform.dispatch.domain.DeliveryAssignment.Status;
import com.supermarket.platform.dispatch.domain.DeliveryAssignmentRepository;
import com.supermarket.platform.dispatch.domain.VehicleType;
import com.supermarket.platform.media.ImageStore;
import com.supermarket.platform.order.domain.CustomerOrder;
import com.supermarket.platform.order.domain.CustomerOrderRepository;
import com.supermarket.platform.order.domain.OrderStatus;
import com.supermarket.platform.store.application.StoreService;
import com.supermarket.platform.store.domain.Store;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What a customer may see of their delivery. The partner's name, number and position are there only while that partner has this
 * order, and the position is held back while they are at another customer's door.
 */
@Service
public class TrackingService {

    private record Partner(Courier courier, VehicleType pace, GeoPoint position, Instant positionAt) {
    }

    private final CustomerOrderRepository orders;
    private final DeliveryAssignmentRepository assignments;
    private final AssignmentService service;
    private final StoreService stores;
    private final DeliveryCodes codes;
    private final ImageStore images;
    private final JdbcClient jdbc;
    private final Clock clock;

    TrackingService(CustomerOrderRepository orders, DeliveryAssignmentRepository assignments, AssignmentService service, StoreService stores,
                    DeliveryCodes codes, ImageStore images, JdbcClient jdbc, Clock clock) {
        this.orders = orders;
        this.assignments = assignments;
        this.service = service;
        this.stores = stores;
        this.codes = codes;
        this.images = images;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * Nobody can follow somebody else's order, except staff. They do not get the code: only the customer can hand that over.
     *
     * @param staff whether this person manages deliveries
     */
    @Transactional(readOnly = true)
    public TrackingView follow(UUID userId, boolean staff, UUID orderId) {
        CustomerOrder order = orders.findById(orderId).filter(found -> staff || found.getUserId().equals(userId))
                .orElseThrow(AssignmentService::noOrder);
        return view(order, order.getUserId().equals(userId));
    }

    private TrackingView view(CustomerOrder order, boolean withCode) {
        Store store = stores.current();
        GeoPoint start = Allocator.placeOf(store);
        GeoPoint door = Allocator.destination(order);
        OrderStatus status = order.getStatus();
        DeliveryAssignment live = assignments.findLive(order.getId()).filter(a -> a.getStatus() == Status.ACCEPTED).orElse(null);
        if (live == null) {
            return new TrackingView(order.getId(), status, store.getDetails().name(), start, door, null, null, null, false, null, null, null);
        }
        Partner partner = partner(live.getPartnerId());
        boolean coming = AssignmentService.ON_THE_ROAD.contains(status);
        boolean elsewhere = !coming && service.isOnTheRoad(live.getPartnerId());
        GeoPoint position = elsewhere ? null : partner.position();
        GeoPoint from = position == null || !coming ? start : position;
        Double left = Travel.roadKm(from, door);
        return new TrackingView(order.getId(), status, store.getDetails().name(), start, door, partner.courier(), position,
                position == null ? null : partner.positionAt(), elsewhere, Travel.rounded(left),
                left == null ? null : arrival(status, partner, start, position, left, elsewhere),
                withCode && coming ? codes.of(live.getId()) : null);
    }

    private Instant arrival(OrderStatus status, Partner partner, GeoPoint store, GeoPoint position, double kmToDoor, boolean elsewhere) {
        double minutes = partner.pace().minutesFor(kmToDoor);
        if (status == OrderStatus.DELIVERY_ASSIGNED) {
            Double kmToStore = Travel.roadKm(position, store);
            minutes += Travel.PICKUP_MINUTES + partner.pace().minutesFor(kmToStore == null ? 0 : kmToStore);
        }
        if (elsewhere) {
            minutes += Travel.MINUTES_PER_DELIVERY;
        }
        return clock.instant().plus(Duration.ofMinutes(Math.max(1, (long) Math.ceil(minutes))));
    }

    private Partner partner(UUID id) {
        return jdbc.sql("""
                select u.full_name, u.phone, p.photo_key, p.last_latitude, p.last_longitude, p.last_location_at, v.vehicle_type, v.registration_number
                from delivery_partners p join users u on u.id = p.user_id left join delivery_vehicles v on v.partner_id = p.id and v.active
                where p.id = :id""").param("id", id)
                .query((rs, n) -> {
                    String type = rs.getString("vehicle_type");
                    VehicleType vehicle = type == null ? null : VehicleType.valueOf(type);
                    var at = rs.getTimestamp("last_location_at");
                    return new Partner(new Courier(rs.getString("full_name"), rs.getString("phone"), images.urls(rs.getString("photo_key")),
                            vehicle, rs.getString("registration_number")), vehicle == null ? VehicleType.SCOOTER : vehicle,
                            GeoPoint.of(rs.getBigDecimal("last_latitude"), rs.getBigDecimal("last_longitude")), at == null ? null : at.toInstant());
                }).single();
    }
}
