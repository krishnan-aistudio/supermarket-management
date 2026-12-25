package com.supermarket.platform.inventory.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/** One line of the stock ledger. The database refuses to change or delete these. */
@Entity
@Table(name = "inventory_transactions")
@EntityListeners(AuditingEntityListener.class)
public class StockMovement {

    public enum Type {
        PURCHASE_IN, STOCK_IN, STOCK_OUT, RESERVE, RELEASE, ONLINE_SALE, POS_SALE, RETURN_IN, ADJUSTMENT, EXPIRED, DAMAGED
    }

    /** What caused the movement, such as a purchase order. */
    public record Reference(String type, UUID id) {
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private UUID inventoryId;
    private UUID batchId;
    @Enumerated(EnumType.STRING)
    private Type transactionType;
    private BigDecimal onHandDelta;
    private BigDecimal reservedDelta = BigDecimal.ZERO;
    private BigDecimal onHandAfter;
    private BigDecimal reservedAfter;
    private String referenceType;
    private UUID referenceId;
    private String reason;
    @CreatedDate
    @Column(updatable = false)
    private Instant createdAt;
    @CreatedBy
    @Column(updatable = false)
    private UUID createdBy;

    protected StockMovement() {
    }

    /** Call after {@code item} has changed, so that the line records the new balance. */
    public StockMovement(InventoryItem item, StockBatch batch, Type type, BigDecimal onHandDelta, BigDecimal reservedDelta,
                         Reference reference, String reason) {
        this.inventoryId = item.getId();
        this.batchId = batch == null ? null : batch.getId();
        this.transactionType = type;
        this.onHandDelta = onHandDelta;
        this.reservedDelta = reservedDelta;
        this.onHandAfter = item.getOnHandQuantity();
        this.reservedAfter = item.getReservedQuantity();
        this.referenceType = reference == null ? null : reference.type();
        this.referenceId = reference == null ? null : reference.id();
        this.reason = reason;
    }

    public UUID getInventoryId() {
        return inventoryId;
    }

    public UUID getBatchId() {
        return batchId;
    }

    public BigDecimal getOnHandDelta() {
        return onHandDelta;
    }
}
