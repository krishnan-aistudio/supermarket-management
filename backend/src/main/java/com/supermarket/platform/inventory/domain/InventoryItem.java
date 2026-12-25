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
import java.util.UUID;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/** How much of one size the store has. Change it only while holding its row lock, and always write a {@link StockMovement}. */
@Entity
@Table(name = "inventory")
@EntityListeners(AuditingEntityListener.class)
public class InventoryItem {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(updatable = false)
    private UUID storeId;
    @Column(updatable = false)
    private UUID variantId;
    private BigDecimal onHandQuantity = BigDecimal.ZERO;
    /** Promised to orders that are not packed yet. */
    private BigDecimal reservedQuantity = BigDecimal.ZERO;
    private BigDecimal reorderLevel = BigDecimal.ZERO;
    @LastModifiedDate
    private Instant updatedAt;
    @Version
    private long version;

    protected InventoryItem() {
    }

    public UUID getId() {
        return id;
    }

    public UUID getVariantId() {
        return variantId;
    }

    public BigDecimal getOnHandQuantity() {
        return onHandQuantity;
    }

    public BigDecimal getReservedQuantity() {
        return reservedQuantity;
    }

    public BigDecimal getAvailableQuantity() {
        return onHandQuantity.subtract(reservedQuantity);
    }

    public void changeOnHand(BigDecimal delta) {
        this.onHandQuantity = onHandQuantity.add(delta);
    }

    public void changeReserved(BigDecimal delta) {
        this.reservedQuantity = reservedQuantity.add(delta);
    }

    public void setReorderLevel(BigDecimal reorderLevel) {
        this.reorderLevel = reorderLevel;
    }
}
