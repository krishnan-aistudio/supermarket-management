package com.supermarket.platform.order.domain;

import jakarta.persistence.Column;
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

/** A product size as it was when it was ordered. Later changes in the catalogue do not touch it. */
@Entity
@Table(name = "order_items")
public class OrderItem {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", updatable = false)
    private CustomerOrder order;
    @Column(updatable = false)
    private UUID variantId;
    private String productName;
    private String variantName;
    private String sku;
    private String hsnCode;
    private BigDecimal quantity;
    /** What was really packed. Null until then. */
    private BigDecimal pickedQuantity;
    private BigDecimal mrp;
    private BigDecimal unitPrice;
    private BigDecimal discount;
    private BigDecimal gstRate;
    private BigDecimal taxAmount;
    private BigDecimal cessRate;
    private BigDecimal cessAmount;
    private BigDecimal lineTotal;

    protected OrderItem() {
    }

    OrderItem(CustomerOrder order, UUID variantId, String productName, String variantName, String sku, String hsnCode,
              BigDecimal quantity, BigDecimal mrp, BigDecimal unitPrice, BigDecimal gstRate, BigDecimal cessRate) {
        this.order = order;
        this.variantId = variantId;
        this.productName = productName;
        this.variantName = variantName;
        this.sku = sku;
        this.hsnCode = hsnCode;
        this.quantity = quantity;
        this.mrp = mrp;
        this.unitPrice = unitPrice;
        this.gstRate = gstRate;
        this.cessRate = cessRate;
    }

    public void setAmounts(BigDecimal discount, BigDecimal taxAmount, BigDecimal cessAmount, BigDecimal lineTotal) {
        this.discount = discount;
        this.taxAmount = taxAmount;
        this.cessAmount = cessAmount;
        this.lineTotal = lineTotal;
    }

    public void setPickedQuantity(BigDecimal pickedQuantity) {
        this.pickedQuantity = pickedQuantity;
    }

    /** What the customer gets and pays for. */
    public BigDecimal getSuppliedQuantity() {
        return pickedQuantity == null ? quantity : pickedQuantity;
    }

    public UUID getId() {
        return id;
    }

    public CustomerOrder getOrder() {
        return order;
    }

    public UUID getVariantId() {
        return variantId;
    }

    public String getProductName() {
        return productName;
    }

    public String getVariantName() {
        return variantName;
    }

    public String getSku() {
        return sku;
    }

    public String getHsnCode() {
        return hsnCode;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public BigDecimal getPickedQuantity() {
        return pickedQuantity;
    }

    public BigDecimal getMrp() {
        return mrp;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public BigDecimal getDiscount() {
        return discount;
    }

    public BigDecimal getGstRate() {
        return gstRate;
    }

    public BigDecimal getTaxAmount() {
        return taxAmount;
    }

    public BigDecimal getCessRate() {
        return cessRate;
    }

    public BigDecimal getCessAmount() {
        return cessAmount;
    }

    public BigDecimal getLineTotal() {
        return lineTotal;
    }
}
