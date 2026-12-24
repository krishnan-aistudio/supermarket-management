package com.supermarket.platform.inventory.domain;

import com.supermarket.platform.catalogue.domain.ProductVariant;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "purchase_order_items")
public class PurchaseOrderItem {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "purchase_order_id", updatable = false)
    private PurchaseOrder purchaseOrder;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "variant_id", updatable = false)
    private ProductVariant variant;
    private BigDecimal orderedQuantity;
    private BigDecimal receivedQuantity = BigDecimal.ZERO;
    private BigDecimal unitCost;
    private BigDecimal gstRate;

    protected PurchaseOrderItem() {
    }

    public PurchaseOrderItem(PurchaseOrder purchaseOrder, ProductVariant variant, BigDecimal orderedQuantity,
                             BigDecimal unitCost, BigDecimal gstRate) {
        this.purchaseOrder = purchaseOrder;
        this.variant = variant;
        this.orderedQuantity = orderedQuantity;
        this.unitCost = unitCost;
        this.gstRate = gstRate;
    }

    public void receive(BigDecimal quantity) {
        receivedQuantity = receivedQuantity.add(quantity);
    }

    public BigDecimal outstanding() {
        return orderedQuantity.subtract(receivedQuantity);
    }

    public boolean isComplete() {
        return outstanding().signum() == 0;
    }

    public UUID getId() {
        return id;
    }

    public ProductVariant getVariant() {
        return variant;
    }

    public BigDecimal getOrderedQuantity() {
        return orderedQuantity;
    }

    public BigDecimal getReceivedQuantity() {
        return receivedQuantity;
    }

    public BigDecimal getUnitCost() {
        return unitCost;
    }

    public BigDecimal getGstRate() {
        return gstRate;
    }
}
