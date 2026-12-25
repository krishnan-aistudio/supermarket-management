package com.supermarket.platform.payment.domain;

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

/** What a customer pays for one online order. */
@Entity
@Table(name = "payments")
public class Payment extends AuditedEntity {

    /** COD is paid to the delivery partner. CASH belongs to the till. */
    public enum Method {
        COD, CASH, UPI, CARD;

        public boolean isOnline() {
            return this == UPI || this == CARD;
        }
    }

    public enum Status { CREATED, AUTHORIZED, CAPTURED, FAILED, CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(updatable = false)
    private UUID orderId;
    @Enumerated(EnumType.STRING)
    private Method method;
    @Enumerated(EnumType.STRING)
    private Status status = Status.CREATED;
    private BigDecimal amount;
    private String provider;
    /** The gateway's name for the whole bill, which may see several attempts. */
    private String providerOrderId;
    /** The attempt that succeeded. */
    private String providerPaymentId;
    private Instant paidAt;

    protected Payment() {
    }

    public Payment(UUID orderId, Method method, BigDecimal amount) {
        this.orderId = orderId;
        this.method = method;
        this.amount = amount;
    }

    public void setProviderOrder(String provider, String providerOrderId) {
        this.provider = provider;
        this.providerOrderId = providerOrderId;
    }

    public void capture(String providerPaymentId, Instant paidAt) {
        this.status = Status.CAPTURED;
        this.providerPaymentId = providerPaymentId;
        this.paidAt = paidAt;
    }

    public void cancel() {
        this.status = Status.CANCELLED;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public Method getMethod() {
        return method;
    }

    public Status getStatus() {
        return status;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getProviderOrderId() {
        return providerOrderId;
    }

    public String getProviderPaymentId() {
        return providerPaymentId;
    }
}
