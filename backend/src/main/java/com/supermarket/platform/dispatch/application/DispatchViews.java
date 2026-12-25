package com.supermarket.platform.dispatch.application;

import com.supermarket.platform.common.geo.GeoPoint;
import com.supermarket.platform.dispatch.domain.DeliveryAssignment;
import com.supermarket.platform.dispatch.domain.DeliveryPartner;
import com.supermarket.platform.dispatch.domain.VehicleType;
import com.supermarket.platform.media.ImageStore.ImageUrls;
import com.supermarket.platform.order.application.OrderViews.DeliveryTime;
import com.supermarket.platform.order.domain.OrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public final class DispatchViews {

    private DispatchViews() {
    }

    public record VehicleView(VehicleType type, @Nullable String registrationNumber, BigDecimal capacityKg) {
    }

    @Schema(description = "A delivery partner as staff see them")
    public record PartnerView(UUID id, String code, String name, String phone, @Nullable ImageUrls photo, DeliveryPartner.Status status,
                              boolean onDuty, String licenceNumber, LocalDate licenceExpiresOn, boolean hasLicenceDocument,
                              @Nullable VehicleView vehicle, int maxActiveDeliveries,
                              @Schema(description = "Empty means everywhere") List<UUID> zoneIds, int activeDeliveries,
                              @Schema(description = "Only while on duty") @Nullable GeoPoint position, @Nullable Instant positionAt,
                              Instant registeredAt) {
    }

    @Schema(description = "How a partner did over some days")
    public record Performance(int offered, int accepted, int rejected, int expired, int completed, int failed, int pending,
                              @Schema(description = "From picking up to handing over") @Nullable Integer averageMinutes,
                              BigDecimal distanceKm, @Nullable BigDecimal earnings, BigDecimal cashCollected) {
    }

    @Schema(description = "A delivery partner as they see themselves")
    public record PartnerProfile(UUID id, String code, String name, @Nullable ImageUrls photo, boolean onDuty, @Nullable VehicleView vehicle,
                                 LocalDate licenceExpiresOn, int maxActiveDeliveries, boolean showsEarnings,
                                 @Schema(description = "Send positions now") boolean keepTracking) {
    }

    public record PickupPlace(String name, @Nullable String phone, String address, GeoPoint place) {
    }

    @Schema(description = "Whom to deliver to. Only from accepting an order until it is delivered.")
    public record DropOff(String name, String phone, String address, @Nullable String landmark, @Nullable String instructions,
                          @Nullable GeoPoint place) {
    }

    @Schema(description = "An order as its delivery partner sees it")
    public record PartnerAssignment(UUID id, UUID orderId, String orderNumber, DeliveryAssignment.Status status, OrderStatus orderStatus,
                                    @Nullable Instant offerExpiresAt, @Schema(description = "Roughly where it goes") String area,
                                    @Nullable BigDecimal distanceKm, int itemCount, BigDecimal loadKg,
                                    @Schema(description = "Cash to collect. 0 when the order is paid.") BigDecimal cashToCollect,
                                    @Nullable BigDecimal earning, DeliveryTime deliveryTime, PickupPlace store, @Nullable DropOff customer,
                                    boolean hasPhoto, @Schema(description = "Too many wrong codes: the store has to finish it") boolean codeLocked) {
    }

    public record PastDelivery(UUID id, String orderNumber, String area, DeliveryAssignment.Status status, Instant endedAt,
                               @Nullable String reason, @Nullable BigDecimal earning, BigDecimal cashCollected) {
    }

    @Schema(description = "What a partner did on one day")
    public record DeliveryDay(LocalDate date, int completed, int failed, @Nullable BigDecimal earnings, BigDecimal cashCollected,
                              List<PastDelivery> deliveries) {
    }

    @Schema(description = "An assignment as staff see it")
    public record StaffAssignment(UUID id, UUID orderId, String orderNumber, OrderStatus orderStatus, UUID partnerId, String partnerCode,
                                  String partnerName, DeliveryAssignment.Method method, DeliveryAssignment.Status status, Instant offeredAt,
                                  @Nullable Instant offerExpiresAt, @Nullable Instant respondedAt, @Nullable Instant pickedUpAt,
                                  @Nullable Instant endedAt, @Nullable String endReason, @Nullable BigDecimal distanceKm, BigDecimal loadKg,
                                  @Nullable BigDecimal earning, boolean hasPhoto, boolean codeConfirmed) {
    }

    /** Why someone is not offered an order automatically. */
    public enum Obstacle {
        INACTIVE, OFF_DUTY, NO_VEHICLE, LICENCE_EXPIRED, OTHER_ZONE, ENOUGH_DELIVERIES, TOO_HEAVY, ANSWERING_ANOTHER_OFFER, ALREADY_ASKED
    }

    @Schema(description = "Someone who could deliver an order")
    public record Candidate(UUID partnerId, String partnerCode, String name, @Nullable VehicleType vehicleType, int activeDeliveries,
                            @Nullable BigDecimal kmToStore, @Schema(description = "Until the order is at the door") int estimatedMinutes,
                            @Schema(description = "Empty when this order can be offered automatically") List<Obstacle> obstacles) {

        /** Staff may overrule the rest. */
        boolean canBeAsked() {
            return !obstacles.contains(Obstacle.INACTIVE) && !obstacles.contains(Obstacle.OFF_DUTY) && !obstacles.contains(Obstacle.NO_VEHICLE);
        }
    }

    public record RoutePoint(double latitude, double longitude, Instant at) {
    }

    @Schema(description = "Who brings the order")
    public record Courier(String name, String phone, @Nullable ImageUrls photo, @Nullable VehicleType vehicleType,
                          @Nullable String registrationNumber) {
    }

    @Schema(description = "Where an order is")
    public record TrackingView(UUID orderId, OrderStatus status, String storeName, GeoPoint store,
                               @Schema(description = "Missing when the address was not placed on the map") @Nullable GeoPoint destination,
                               @Schema(description = "From accepting the order until it is delivered") @Nullable Courier courier,
                               @Schema(description = "Not shown while they finish another delivery") @Nullable GeoPoint position,
                               @Nullable Instant positionAt, boolean finishingAnotherDelivery,
                               @Schema(description = "What is left of the way to the door") @Nullable BigDecimal distanceKm,
                               @Nullable Instant estimatedArrivalAt,
                               @Schema(description = "The customer says it at the door. Only for them, once the order is on its way.")
                               @Nullable String deliveryCode) {
    }
}
