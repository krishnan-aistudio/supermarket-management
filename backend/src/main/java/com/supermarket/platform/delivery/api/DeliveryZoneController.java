package com.supermarket.platform.delivery.api;

import com.supermarket.platform.delivery.application.ZoneService;
import com.supermarket.platform.delivery.domain.DeliverySlot;
import com.supermarket.platform.delivery.domain.DeliveryZone;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Admin: delivery zones and slots")
@RestController
@RequestMapping("/api/v1/admin/delivery/zones")
@PreAuthorize("hasAuthority('delivery:manage')")
class DeliveryZoneController {

    record ZoneRequest(
            @NotBlank @Size(max = 80) String name,
            @Schema(description = "The PIN codes served. Leave empty to go by distance alone.")
            @NotNull @Size(max = 500) Set<@NotNull @Pattern(regexp = "[1-9][0-9]{5}", message = "must be a 6-digit PIN code") String> pincodes,
            @Schema(description = "Distance from the store. With PIN codes, an address must satisfy both.")
            @Positive @Digits(integer = 4, fraction = 2) BigDecimal radiusKm,
            @NotNull @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal minOrderValue,
            @NotNull @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal standardFee,
            @Schema(description = "Standard delivery is free from this order value. Leave out for never.")
            @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal freeDeliveryThreshold,
            @NotNull Boolean expressEnabled,
            @NotNull @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal expressFee,
            @NotNull Boolean active) {

        DeliveryZone.Details toDetails() {
            return new DeliveryZone.Details(name.trim(), radiusKm, minOrderValue, standardFee, freeDeliveryThreshold, expressEnabled,
                    expressFee, active);
        }
    }

    record ZoneResponse(UUID id, String name, List<String> pincodes, @Nullable BigDecimal radiusKm, BigDecimal minOrderValue,
                        BigDecimal standardFee, @Nullable BigDecimal freeDeliveryThreshold, boolean expressEnabled,
                        BigDecimal expressFee, boolean active) {
        static ZoneResponse of(DeliveryZone zone) {
            DeliveryZone.Details d = zone.getDetails();
            return new ZoneResponse(zone.getId(), d.name(), zone.getPincodes().stream().sorted().toList(), d.radiusKm(), d.minOrderValue(),
                    d.standardFee(), d.freeDeliveryThreshold(), d.expressEnabled(), d.expressFee(), d.active());
        }
    }

    record NewSlotsRequest(
            @NotEmpty Set<@NotNull DayOfWeek> days,
            @NotNull @Schema(type = "string", example = "09:00") LocalTime startsAt,
            @NotNull @Schema(type = "string", example = "11:00") LocalTime endsAt,
            @Schema(description = "Orders close this many minutes before the start") @NotNull @Min(0) @Max(2880) Integer cutoffMinutes,
            @NotNull @Min(1) @Max(10_000) Integer maxOrders) {

        @AssertTrue(message = "endsAt must be after startsAt")
        @Schema(hidden = true)
        boolean isEndAfterStart() {
            return startsAt == null || endsAt == null || endsAt.isAfter(startsAt);
        }
    }

    record SlotLimitsRequest(@NotNull @Min(0) @Max(2880) Integer cutoffMinutes, @NotNull @Min(1) @Max(10_000) Integer maxOrders,
                             @NotNull Boolean active) {
    }

    record SlotResponse(UUID id, DayOfWeek day, @Schema(type = "string") LocalTime startsAt, @Schema(type = "string") LocalTime endsAt,
                        int cutoffMinutes, int maxOrders, boolean active) {
        static SlotResponse of(DeliverySlot slot) {
            return new SlotResponse(slot.getId(), slot.getDay(), slot.getStartsAt(), slot.getEndsAt(), slot.getCutoffMinutes(),
                    slot.getMaxOrders(), slot.isActive());
        }
    }

    private final ZoneService zones;

    DeliveryZoneController(ZoneService zones) {
        this.zones = zones;
    }

    @GetMapping
    List<ZoneResponse> zones() {
        return zones.all().stream().map(ZoneResponse::of).toList();
    }

    @Operation(summary = "Add an area to deliver to", description = "Needs PIN codes, a radius, or both. Then add its delivery slots.")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ZoneResponse createZone(@Valid @RequestBody ZoneRequest request) {
        return ZoneResponse.of(zones.create(request.toDetails(), request.pincodes()));
    }

    @PutMapping("/{id}")
    ZoneResponse updateZone(@PathVariable UUID id, @Valid @RequestBody ZoneRequest request) {
        return ZoneResponse.of(zones.update(id, request.toDetails(), request.pincodes()));
    }

    @GetMapping("/{id}/slots")
    List<SlotResponse> slots(@PathVariable UUID id) {
        return zones.slots(id).stream().map(SlotResponse::of).toList();
    }

    @Operation(summary = "Add a weekly slot on one or more days")
    @PostMapping("/{id}/slots")
    @ResponseStatus(HttpStatus.CREATED)
    List<SlotResponse> addSlots(@PathVariable UUID id, @Valid @RequestBody NewSlotsRequest request) {
        return zones.addSlots(id, request.days(), request.startsAt(), request.endsAt(), request.cutoffMinutes(), request.maxOrders())
                .stream().map(SlotResponse::of).toList();
    }

    @Operation(summary = "Change a slot's limits, or switch it off",
            description = "Its day and times cannot change, because orders point at it. Orders already booked stay booked.")
    @PutMapping("/{id}/slots/{slotId}")
    SlotResponse updateSlot(@PathVariable UUID id, @PathVariable UUID slotId, @Valid @RequestBody SlotLimitsRequest request) {
        return SlotResponse.of(zones.updateSlot(id, slotId, request.cutoffMinutes(), request.maxOrders(), request.active()));
    }
}
