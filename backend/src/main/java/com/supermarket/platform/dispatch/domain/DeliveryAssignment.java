package com.supermarket.platform.dispatch.domain;

import com.supermarket.platform.common.persistence.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One order offered to one partner, and what came of it. While it is OFFERED or ACCEPTED it is "live", and the database allows
 * only one live assignment for each order.
 */
@Entity
@Table(name = "delivery_assignments")
public class DeliveryAssignment extends AuditedEntity {

    public enum Method { AUTOMATIC, MANUAL, REASSIGNMENT }

    public enum Status {
        OFFERED, ACCEPTED, REJECTED, EXPIRED, REASSIGNED, COMPLETED, FAILED, CANCELLED;

        public boolean isLive() {
            return this == OFFERED || this == ACCEPTED;
        }
    }

    private static final int MAX_REASON = 300;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(updatable = false)
    private UUID orderId;
    @Column(updatable = false)
    private UUID partnerId;
    @Enumerated(EnumType.STRING)
    @Column(updatable = false)
    private Method assignmentMethod;
    @Enumerated(EnumType.STRING)
    private Status status = Status.OFFERED;
    @Column(updatable = false)
    private Instant offeredAt;
    @Column(updatable = false)
    private Instant offerExpiresAt;
    private Instant respondedAt;
    private Instant pickedUpAt;
    private Instant endedAt;
    private String endReason;
    @Column(updatable = false)
    private BigDecimal distanceKm;
    @Column(updatable = false)
    private BigDecimal loadKg;
    @Column(updatable = false)
    private BigDecimal earningAmount;
    /** Counted by a statement of its own, which stays when the rest of a request is rolled back. */
    @Column(insertable = false, updatable = false)
    private short codeAttempts;

    protected DeliveryAssignment() {
    }

    /**
     * @param offerExpiresAt null when the offer waits for an answer
     * @param distanceKm     by road from the store to the customer, null when the address is not on the map
     * @param earningAmount  what the partner earns by delivering it, null when the store does not use this
     */
    public DeliveryAssignment(UUID orderId, UUID partnerId, Method method, Instant offeredAt, Instant offerExpiresAt,
                              BigDecimal distanceKm, BigDecimal loadKg, BigDecimal earningAmount) {
        this.orderId = orderId;
        this.partnerId = partnerId;
        this.assignmentMethod = method;
        this.offeredAt = offeredAt;
        this.offerExpiresAt = offerExpiresAt;
        this.distanceKm = distanceKm;
        this.loadKg = loadKg;
        this.earningAmount = earningAmount;
    }

    public void accept(Instant now) {
        status = Status.ACCEPTED;
        respondedAt = now;
    }

    public void reject(Instant now, String reason) {
        respondedAt = now;
        end(Status.REJECTED, now, reason);
    }

    public void end(Status outcome, Instant now, String reason) {
        status = outcome;
        endedAt = now;
        endReason = reason == null || reason.length() <= MAX_REASON ? reason : reason.substring(0, MAX_REASON);
    }

    public void pickedUp(Instant now) {
        if (pickedUpAt == null) {
            pickedUpAt = now;
        }
    }

    public boolean isExpired(Instant now) {
        return status == Status.OFFERED && offerExpiresAt != null && !offerExpiresAt.isAfter(now);
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public UUID getPartnerId() {
        return partnerId;
    }

    public Method getAssignmentMethod() {
        return assignmentMethod;
    }

    public Status getStatus() {
        return status;
    }

    public Instant getOfferedAt() {
        return offeredAt;
    }

    public Instant getOfferExpiresAt() {
        return offerExpiresAt;
    }

    public Instant getRespondedAt() {
        return respondedAt;
    }

    public Instant getPickedUpAt() {
        return pickedUpAt;
    }

    public Instant getEndedAt() {
        return endedAt;
    }

    public String getEndReason() {
        return endReason;
    }

    public BigDecimal getDistanceKm() {
        return distanceKm;
    }

    public BigDecimal getLoadKg() {
        return loadKg;
    }

    public BigDecimal getEarningAmount() {
        return earningAmount;
    }

    public short getCodeAttempts() {
        return codeAttempts;
    }
}
