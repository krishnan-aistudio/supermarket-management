package com.supermarket.platform.inventory.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/** Goods that arrived together and expire together. */
@Entity
@Table(name = "inventory_batches")
@EntityListeners(AuditingEntityListener.class)
public class StockBatch {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(updatable = false)
    private UUID inventoryId;
    @Column(updatable = false)
    private UUID purchaseOrderItemId;
    private String batchNumber;
    private LocalDate manufacturedOn;
    private LocalDate expiresOn;
    private BigDecimal receivedQuantity = BigDecimal.ZERO;
    private BigDecimal remainingQuantity = BigDecimal.ZERO;
    private BigDecimal unitCost;
    @CreatedDate
    @Column(updatable = false)
    private Instant createdAt;
    @CreatedBy
    @Column(updatable = false)
    private UUID createdBy;
    @Version
    private long version;

    protected StockBatch() {
    }

    public StockBatch(UUID inventoryId, UUID purchaseOrderItemId, String batchNumber, LocalDate manufacturedOn,
                      LocalDate expiresOn, BigDecimal unitCost) {
        this.inventoryId = inventoryId;
        this.purchaseOrderItemId = purchaseOrderItemId;
        this.batchNumber = batchNumber;
        this.manufacturedOn = manufacturedOn;
        this.expiresOn = expiresOn;
        this.unitCost = unitCost;
    }

    public void add(BigDecimal quantity) {
        receivedQuantity = receivedQuantity.add(quantity);
        remainingQuantity = remainingQuantity.add(quantity);
    }

    public void take(BigDecimal quantity) {
        remainingQuantity = remainingQuantity.subtract(quantity);
    }

    /** Puts back what was taken for a sale that did not happen after all. */
    public void giveBack(BigDecimal quantity) {
        remainingQuantity = remainingQuantity.add(quantity);
    }

    public UUID getId() {
        return id;
    }

    public UUID getInventoryId() {
        return inventoryId;
    }

    public String getBatchNumber() {
        return batchNumber;
    }

    public LocalDate getExpiresOn() {
        return expiresOn;
    }

    public BigDecimal getRemainingQuantity() {
        return remainingQuantity;
    }
}
