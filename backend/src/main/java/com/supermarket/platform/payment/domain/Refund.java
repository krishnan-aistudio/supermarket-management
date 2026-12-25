package com.supermarket.platform.payment.domain;

import com.supermarket.platform.common.persistence.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Money that goes back to the customer. */
@Entity
@Table(name = "refunds")
public class Refund extends AuditedEntity {

    /** REQUESTED waits for us, and PROCESSING for the bank. */
    public enum Status { REQUESTED, PROCESSING, COMPLETED, FAILED, REJECTED }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payment_id", updatable = false)
    private Payment payment;
    @Column(updatable = false)
    private UUID orderIssueId;
    @Column(updatable = false)
    private BigDecimal amount;
    @Column(updatable = false)
    private String reason;
    @Enumerated(EnumType.STRING)
    private Status status = Status.REQUESTED;
    private String providerRefundId;
    private Instant processedAt;

    protected Refund() {
    }

    public Refund(Payment payment, UUID orderIssueId, BigDecimal amount, String reason) {
        this.payment = payment;
        this.orderIssueId = orderIssueId;
        this.amount = amount;
        this.reason = reason;
    }

    public boolean isUnfinished() {
        return status == Status.REQUESTED || status == Status.PROCESSING;
    }

    public void sent(String providerRefundId) {
        this.providerRefundId = providerRefundId;
        this.status = Status.PROCESSING;
    }

    public void complete(Instant at) {
        this.status = Status.COMPLETED;
        this.processedAt = at;
    }

    public void fail(Instant at) {
        this.status = Status.FAILED;
        this.processedAt = at;
    }

    public UUID getId() {
        return id;
    }

    public Payment getPayment() {
        return payment;
    }

    public UUID getOrderIssueId() {
        return orderIssueId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getReason() {
        return reason;
    }

    public Status getStatus() {
        return status;
    }

    public String getProviderRefundId() {
        return providerRefundId;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }
}
