package com.supermarket.platform.dispatch.domain;

import com.supermarket.platform.common.persistence.AuditedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;

/** A partner has one active vehicle. The ones they used before stay on record. */
@Entity
@Table(name = "delivery_vehicles")
public class DeliveryVehicle extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private UUID partnerId;
    @Enumerated(EnumType.STRING)
    private VehicleType vehicleType;
    private String registrationNumber;
    private BigDecimal capacityKg;
    private boolean active = true;

    protected DeliveryVehicle() {
    }

    public DeliveryVehicle(UUID partnerId, VehicleType vehicleType, String registrationNumber, BigDecimal capacityKg) {
        this.registrationNumber = registrationNumber;
        assign(partnerId, vehicleType, capacityKg);
    }

    public final void assign(UUID partnerId, VehicleType vehicleType, BigDecimal capacityKg) {
        this.partnerId = partnerId;
        this.vehicleType = vehicleType;
        this.capacityKg = capacityKg;
        this.active = true;
    }

    public void retire() {
        active = false;
    }

    public UUID getId() {
        return id;
    }

    public UUID getPartnerId() {
        return partnerId;
    }

    public VehicleType getVehicleType() {
        return vehicleType;
    }

    public String getRegistrationNumber() {
        return registrationNumber;
    }

    public BigDecimal getCapacityKg() {
        return capacityKg;
    }

    public boolean isActive() {
        return active;
    }
}
