package com.supermarket.platform.delivery.application;

import com.supermarket.platform.audit.application.AuditService;
import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.delivery.domain.DeliverySlot;
import com.supermarket.platform.delivery.domain.DeliverySlotRepository;
import com.supermarket.platform.delivery.domain.DeliveryZone;
import com.supermarket.platform.delivery.domain.DeliveryZoneRepository;
import com.supermarket.platform.store.application.StoreService;
import com.supermarket.platform.store.domain.Store;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Where the store delivers, for how much, and at what times. */
@Service
public class ZoneService {

    private static final double EARTH_RADIUS_KM = 6371;

    private final DeliveryZoneRepository zones;
    private final DeliverySlotRepository slots;
    private final StoreService stores;
    private final AuditService audit;

    ZoneService(DeliveryZoneRepository zones, DeliverySlotRepository slots, StoreService stores, AuditService audit) {
        this.zones = zones;
        this.slots = slots;
        this.stores = stores;
        this.audit = audit;
    }

    /**
     * The zone that delivers to this address. A zone that lists the PIN code goes before one that only has a radius, and a
     * small radius before a large one.
     */
    @Transactional(readOnly = true)
    public Optional<DeliveryZone> zoneFor(String pincode, BigDecimal latitude, BigDecimal longitude) {
        Store store = stores.current();
        Double distance = latitude == null ? null : distanceKm(store.getDetails().latitude().doubleValue(),
                store.getDetails().longitude().doubleValue(), latitude.doubleValue(), longitude.doubleValue());
        return zones.findByStoreIdOrderByDetailsName(store.getId()).stream()
                .filter(zone -> zone.getDetails().active() && zone.covers(pincode, distance))
                .min(Comparator.comparing((DeliveryZone zone) -> zone.getPincodes().isEmpty())
                        .thenComparing(zone -> zone.getDetails().radiusKm(), Comparator.nullsLast(Comparator.naturalOrder())));
    }

    @Transactional(readOnly = true)
    public List<DeliveryZone> all() {
        return zones.findByStoreIdOrderByDetailsName(stores.current().getId());
    }

    @Transactional
    public DeliveryZone create(DeliveryZone.Details details, Collection<String> pincodes) {
        check(null, details, pincodes);
        DeliveryZone zone = zones.save(new DeliveryZone(stores.current().getId(), details, pincodes));
        audit.success("DELIVERY_ZONE_CREATED", "DELIVERY_ZONE", zone.getId(), Map.of("name", details.name()));
        return zone;
    }

    @Transactional
    public DeliveryZone update(UUID id, DeliveryZone.Details details, Collection<String> pincodes) {
        DeliveryZone zone = zone(id);
        check(id, details, pincodes);
        zone.update(details, pincodes);
        audit.success("DELIVERY_ZONE_UPDATED", "DELIVERY_ZONE", id, Map.of("name", details.name(), "active", details.active()));
        return zone;
    }

    @Transactional(readOnly = true)
    public List<DeliverySlot> slots(UUID zoneId) {
        return slots.findByZoneIdOrderByDayOfWeekAscStartsAtAsc(zone(zoneId).getId());
    }

    /** Adds the same time on each of {@code days}. */
    @Transactional
    public List<DeliverySlot> addSlots(UUID zoneId, Collection<DayOfWeek> days, LocalTime startsAt, LocalTime endsAt,
                                       int cutoffMinutes, int maxOrders) {
        zone(zoneId);
        for (DayOfWeek day : days) {
            if (slots.existsByZoneIdAndDayOfWeekAndStartsAt(zoneId, (short) day.getValue(), startsAt)) {
                throw ApiException.conflict("SLOT_EXISTS", "There is already a slot on " + day + " at " + startsAt + ".");
            }
            var slot = new DeliverySlot(zoneId, day, startsAt, endsAt);
            slot.setLimits(cutoffMinutes, maxOrders, true);
            slots.save(slot);
        }
        audit.success("DELIVERY_SLOTS_ADDED", "DELIVERY_ZONE", zoneId, Map.of("startsAt", startsAt.toString(), "days", days.size()));
        return slots(zoneId);
    }

    @Transactional
    public DeliverySlot updateSlot(UUID zoneId, UUID slotId, int cutoffMinutes, int maxOrders, boolean active) {
        DeliverySlot slot = slots.findByIdAndZoneId(slotId, zoneId).orElseThrow(() -> ApiException.notFound("Delivery slot not found."));
        slot.setLimits(cutoffMinutes, maxOrders, active);
        audit.success("DELIVERY_SLOT_UPDATED", "DELIVERY_SLOT", slotId, Map.of("maxOrders", maxOrders, "active", active));
        return slot;
    }

    private DeliveryZone zone(UUID id) {
        return zones.findById(id).orElseThrow(() -> ApiException.notFound("Delivery zone not found."));
    }

    private void check(UUID id, DeliveryZone.Details details, Collection<String> pincodes) {
        if (details.radiusKm() == null && pincodes.isEmpty()) {
            throw ApiException.badRequest("ZONE_WITHOUT_AREA", "Give the zone PIN codes, a radius, or both.");
        }
        for (DeliveryZone other : all()) {
            if (other.getId().equals(id)) {
                continue;
            }
            if (other.getDetails().name().equalsIgnoreCase(details.name())) {
                throw ApiException.conflict("ZONE_NAME_TAKEN", "Another zone is already called " + details.name() + ".");
            }
            if (details.active() && other.getDetails().active()) {
                other.getPincodes().stream().filter(pincodes::contains).findFirst().ifPresent(shared -> {
                    throw ApiException.conflict("PINCODE_IN_OTHER_ZONE",
                            "PIN code " + shared + " already belongs to " + other.getDetails().name() + ".");
                });
            }
        }
    }

    /** As the crow flies. */
    static double distanceKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.pow(Math.sin(dLat / 2), 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.pow(Math.sin(dLon / 2), 2);
        return 2 * EARTH_RADIUS_KM * Math.asin(Math.sqrt(a));
    }
}
