package com.supermarket.platform.delivery.domain;

import com.supermarket.platform.common.persistence.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.UUID;

/**
 * A time customers can choose, every week on the same day. Its day and times never change, because past orders point at it:
 * to move a slot, switch it off and add another.
 */
@Entity
@Table(name = "delivery_slots")
public class DeliverySlot extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(updatable = false)
    private UUID zoneId;
    /** 1 is Monday. */
    @Column(updatable = false)
    private short dayOfWeek;
    @Column(updatable = false)
    private LocalTime startsAt;
    @Column(updatable = false)
    private LocalTime endsAt;
    private int cutoffMinutes;
    private int maxOrders;
    private boolean active = true;

    protected DeliverySlot() {
    }

    public DeliverySlot(UUID zoneId, DayOfWeek day, LocalTime startsAt, LocalTime endsAt) {
        this.zoneId = zoneId;
        this.dayOfWeek = (short) day.getValue();
        this.startsAt = startsAt;
        this.endsAt = endsAt;
    }

    /** @param cutoffMinutes how long before the start the last order is taken */
    public void setLimits(int cutoffMinutes, int maxOrders, boolean active) {
        this.cutoffMinutes = cutoffMinutes;
        this.maxOrders = maxOrders;
        this.active = active;
    }

    public UUID getId() {
        return id;
    }

    public UUID getZoneId() {
        return zoneId;
    }

    public DayOfWeek getDay() {
        return DayOfWeek.of(dayOfWeek);
    }

    public LocalTime getStartsAt() {
        return startsAt;
    }

    public LocalTime getEndsAt() {
        return endsAt;
    }

    public int getCutoffMinutes() {
        return cutoffMinutes;
    }

    public int getMaxOrders() {
        return maxOrders;
    }

    public boolean isActive() {
        return active;
    }
}
