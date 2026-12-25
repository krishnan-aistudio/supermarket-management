package com.supermarket.platform.dispatch.domain;

import com.supermarket.platform.common.persistence.AuditedEntity;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * What the store knows about a delivery partner besides their account. Their latest position is in the same table but not here,
 * because it changes every few seconds while others edit the rest: {@code LocationService} writes it.
 */
@Entity
@Table(name = "delivery_partners")
public class DeliveryPartner extends AuditedEntity {

    public enum Status { ACTIVE, INACTIVE }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(updatable = false)
    private UUID userId;
    @Column(updatable = false)
    private UUID storeId;
    @Column(updatable = false)
    private String partnerCode;
    private String photoKey;
    private String licenceNumber;
    private LocalDate licenceExpiresOn;
    private String licenceDocumentKey;
    @Enumerated(EnumType.STRING)
    private Status status = Status.ACTIVE;
    private boolean onDuty;
    private short maxActiveDeliveries;
    @ElementCollection
    @CollectionTable(name = "delivery_partner_zones", joinColumns = @JoinColumn(name = "partner_id"))
    @Column(name = "zone_id")
    private Set<UUID> zoneIds = new HashSet<>();

    protected DeliveryPartner() {
    }

    public DeliveryPartner(UUID userId, UUID storeId, String partnerCode) {
        this.userId = userId;
        this.storeId = storeId;
        this.partnerCode = partnerCode;
    }

    /** @param zones where they work. Empty means everywhere */
    public void update(String licenceNumber, LocalDate licenceExpiresOn, int maxActiveDeliveries, Collection<UUID> zones) {
        this.licenceNumber = licenceNumber;
        this.licenceExpiresOn = licenceExpiresOn;
        this.maxActiveDeliveries = (short) maxActiveDeliveries;
        zoneIds.retainAll(zones);
        zoneIds.addAll(zones);
    }

    public boolean isLicenceValidOn(LocalDate day) {
        return !licenceExpiresOn.isBefore(day);
    }

    public void setActive(boolean active) {
        status = active ? Status.ACTIVE : Status.INACTIVE;
    }

    public void setOnDuty(boolean onDuty) {
        this.onDuty = onDuty;
    }

    public void setPhotoKey(String photoKey) {
        this.photoKey = photoKey;
    }

    public void setLicenceDocumentKey(String licenceDocumentKey) {
        this.licenceDocumentKey = licenceDocumentKey;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public UUID getStoreId() {
        return storeId;
    }

    public String getPartnerCode() {
        return partnerCode;
    }

    public String getPhotoKey() {
        return photoKey;
    }

    public String getLicenceNumber() {
        return licenceNumber;
    }

    public LocalDate getLicenceExpiresOn() {
        return licenceExpiresOn;
    }

    public String getLicenceDocumentKey() {
        return licenceDocumentKey;
    }

    public boolean isActive() {
        return status == Status.ACTIVE;
    }

    public boolean isOnDuty() {
        return onDuty;
    }

    public short getMaxActiveDeliveries() {
        return maxActiveDeliveries;
    }

    public Set<UUID> getZoneIds() {
        return zoneIds;
    }
}
