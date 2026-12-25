package com.supermarket.platform.dispatch.application;

import com.supermarket.platform.audit.application.AuditService;
import com.supermarket.platform.common.config.BusinessDay;
import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.common.geo.GeoPoint;
import com.supermarket.platform.common.validation.PhoneNumbers;
import com.supermarket.platform.delivery.application.ZoneService;
import com.supermarket.platform.delivery.domain.DeliveryZone;
import com.supermarket.platform.dispatch.domain.DeliveryPartner;
import com.supermarket.platform.dispatch.domain.DeliveryPartnerRepository;
import com.supermarket.platform.dispatch.domain.DeliveryVehicle;
import com.supermarket.platform.dispatch.domain.DeliveryVehicleRepository;
import com.supermarket.platform.dispatch.domain.VehicleType;
import com.supermarket.platform.media.ImageStore;
import com.supermarket.platform.staff.application.StaffService;
import com.supermarket.platform.store.application.StoreService;
import com.supermarket.platform.user.domain.Role;
import com.supermarket.platform.user.domain.User;
import com.supermarket.platform.user.domain.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Delivery partners: their account, licence and vehicle, and whether they are working. */
@Service
public class PartnerService {

    /** @param registrationNumber null for a bicycle */
    public record Vehicle(VehicleType type, String registrationNumber, BigDecimal capacityKg) {
    }

    /** @param zoneIds empty when they deliver everywhere */
    public record Terms(String licenceNumber, LocalDate licenceExpiresOn, int maxActiveDeliveries, Set<UUID> zoneIds, Vehicle vehicle) {
    }

    private static final String ENTITY = "DELIVERY_PARTNER";
    private static final int PHOTO_EDGE = 600;
    private static final int DOCUMENT_EDGE = 2000;

    private final DeliveryPartnerRepository partners;
    private final DeliveryVehicleRepository vehicles;
    private final UserRepository users;
    private final StaffService staff;
    private final StoreService stores;
    private final ZoneService zones;
    private final AssignmentService assignments;
    private final LocationService locations;
    private final ImageStore images;
    private final AuditService audit;
    private final PhoneNumbers phoneNumbers;
    private final BusinessDay businessDay;

    PartnerService(DeliveryPartnerRepository partners, DeliveryVehicleRepository vehicles, UserRepository users, StaffService staff,
                   StoreService stores, ZoneService zones, AssignmentService assignments, LocationService locations, ImageStore images,
                   AuditService audit, PhoneNumbers phoneNumbers, BusinessDay businessDay) {
        this.partners = partners;
        this.vehicles = vehicles;
        this.users = users;
        this.staff = staff;
        this.stores = stores;
        this.zones = zones;
        this.assignments = assignments;
        this.locations = locations;
        this.images = images;
        this.audit = audit;
        this.phoneNumbers = phoneNumbers;
        this.businessDay = businessDay;
    }

    /** Creates the account too, unless staff gave this phone number the delivery role before. */
    @Transactional
    public UUID register(String phone, String name, Terms terms) {
        User user = users.findWithRolesByPhone(phoneNumbers.normalize(phone))
                .filter(known -> known.roleCodes().contains(Role.DELIVERY_PARTNER))
                .orElseGet(() -> staff.create(phone, name, Set.of(Role.DELIVERY_PARTNER)));
        return register(user.getId(), terms);
    }

    /** @param userId someone who already has the delivery role */
    @Transactional
    public UUID register(UUID userId, Terms terms) {
        if (partners.existsByUserId(userId)) {
            throw ApiException.conflict("ALREADY_REGISTERED", "This number already belongs to a delivery partner.");
        }
        var partner = new DeliveryPartner(userId, stores.current().getId(), "DP-%04d".formatted(partners.nextCode()));
        apply(partner, terms);
        partners.saveAndFlush(partner);
        useVehicle(partner.getId(), terms.vehicle());
        audit.success("DELIVERY_PARTNER_REGISTERED", ENTITY, partner.getId(), Map.of("code", partner.getPartnerCode()));
        return partner.getId();
    }

    /**
     * @param name  null leaves it as it is
     * @param phone null leaves it as it is. A new number signs them out
     */
    @Transactional
    public void update(UUID id, String name, String phone, Terms terms) {
        DeliveryPartner partner = lock(id);
        if (name != null || phone != null) {
            staff.update(partner.getUserId(), name, phone);
        }
        apply(partner, terms);
        useVehicle(id, terms.vehicle());
        audit.success("DELIVERY_PARTNER_UPDATED", ENTITY, id, Map.of("code", partner.getPartnerCode()));
    }

    /** Their account stays, because they may shop here too. Without an active partner behind it, the delivery app does nothing. */
    @Transactional
    public void setActive(UUID id, boolean active) {
        DeliveryPartner partner = active ? lock(id) : endDuty(id, "Partner deactivated");
        partner.setActive(active);
        audit.success(active ? "DELIVERY_PARTNER_ACTIVATED" : "DELIVERY_PARTNER_DEACTIVATED", ENTITY, id,
                Map.of("code", partner.getPartnerCode()));
    }

    @Transactional
    public void setPhoto(UUID id, byte[] picture) {
        DeliveryPartner partner = lock(id);
        String old = partner.getPhotoKey();
        partner.setPhotoKey(images.save("partners", picture, PHOTO_EDGE));
        if (old != null) {
            images.delete(old);
        }
    }

    @Transactional
    public void setLicenceDocument(UUID id, byte[] picture) {
        DeliveryPartner partner = lock(id);
        String old = partner.getLicenceDocumentKey();
        partner.setLicenceDocumentKey(images.savePrivate("licences/" + id, picture, DOCUMENT_EDGE));
        if (old != null) {
            images.delete(old);
        }
        audit.success("LICENCE_DOCUMENT_UPLOADED", ENTITY, id, Map.of("code", partner.getPartnerCode()));
    }

    /** Personal papers, so each look is on record. */
    @Transactional
    public byte[] licenceDocument(UUID id) {
        DeliveryPartner partner = partners.findById(id).orElseThrow(PartnerService::unknown);
        if (partner.getLicenceDocumentKey() == null) {
            throw ApiException.notFound("No licence document was uploaded.");
        }
        audit.success("LICENCE_DOCUMENT_VIEWED", ENTITY, id, Map.of("code", partner.getPartnerCode()));
        return images.read(partner.getLicenceDocumentKey());
    }

    /**
     * Starts or ends a partner's working time. Ending it gives back what they did not collect yet, and forgets where they are.
     *
     * @param position where they start, null when the phone does not know
     */
    @Transactional
    public void setDuty(UUID userId, boolean onDuty, GeoPoint position) {
        UUID id = assignments.activePartner(userId);
        if (!onDuty) {
            endDuty(id, "Partner went off duty");
            audit.success("DELIVERY_DUTY_ENDED", ENTITY, id, Map.of());
            return;
        }
        DeliveryPartner partner = lock(id);
        if (vehicles.findByPartnerIdAndActiveTrue(id).isEmpty()) {
            throw ApiException.conflict("NO_VEHICLE", "The store has to register your vehicle first.");
        }
        if (!partner.isLicenceValidOn(businessDay.today())) {
            throw ApiException.conflict("LICENCE_EXPIRED", "Your licence has expired. Show the new one to the store.");
        }
        if (!partner.isOnDuty()) {
            partner.setOnDuty(true);
            partners.saveAndFlush(partner);
            audit.success("DELIVERY_DUTY_STARTED", ENTITY, id, Map.of());
        }
        if (position != null) {
            locations.startAt(id, position);
        }
    }

    private DeliveryPartner endDuty(UUID id, String reason) {
        DeliveryPartner partner = assignments.freeUp(id, reason);
        partner.setOnDuty(false);
        locations.forget(id);
        return partner;
    }

    private void apply(DeliveryPartner partner, Terms terms) {
        Set<UUID> known = zones.all().stream().map(DeliveryZone::getId).collect(Collectors.toSet());
        if (!known.containsAll(terms.zoneIds())) {
            throw ApiException.badRequest("UNKNOWN_ZONE", "One of the delivery zones does not exist.");
        }
        partner.update(terms.licenceNumber().strip().toUpperCase(Locale.ROOT), terms.licenceExpiresOn(), terms.maxActiveDeliveries(),
                terms.zoneIds());
    }

    private void useVehicle(UUID partnerId, Vehicle wanted) {
        String number = wanted.registrationNumber() == null || wanted.registrationNumber().isBlank() ? null
                : wanted.registrationNumber().replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
        if (number == null && wanted.type() != VehicleType.BICYCLE) {
            throw ApiException.badRequest("REGISTRATION_REQUIRED", "Enter the vehicle's registration number.");
        }
        DeliveryVehicle current = vehicles.findByPartnerIdAndActiveTrue(partnerId).orElse(null);
        DeliveryVehicle next = number == null ? null : vehicles.findByRegistrationNumber(number).orElse(null);
        if (number == null && current != null && current.getRegistrationNumber() == null) {
            next = current;
        }
        if (next != null && next.isActive() && !next.getPartnerId().equals(partnerId)) {
            throw ApiException.conflict("VEHICLE_IN_USE", "Another partner drives this vehicle.");
        }
        if (current != null && current != next) {
            current.retire();
            // The database allows one active vehicle, so the old one has to go first.
            vehicles.saveAndFlush(current);
        }
        if (next == null) {
            vehicles.save(new DeliveryVehicle(partnerId, wanted.type(), number, wanted.capacityKg()));
        } else {
            next.assign(partnerId, wanted.type(), wanted.capacityKg());
        }
    }

    private DeliveryPartner lock(UUID id) {
        return partners.lock(id).orElseThrow(PartnerService::unknown);
    }

    static ApiException unknown() {
        return ApiException.notFound("Delivery partner not found.");
    }
}
