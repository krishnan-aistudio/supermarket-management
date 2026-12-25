package com.supermarket.platform.inventory.domain;

import com.supermarket.platform.common.persistence.AuditedEntity;
import jakarta.persistence.CascadeType;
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
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Goods ordered from a supplier. Costs exclude GST, as they do on a supplier's invoice. */
@Entity
@Table(name = "purchase_orders")
public class PurchaseOrder extends AuditedEntity {

    public enum Status { DRAFT, ORDERED, PARTIALLY_RECEIVED, RECEIVED, CANCELLED }

    private static final BigDecimal HUNDRED = new BigDecimal(100);

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(updatable = false)
    private String poNumber;
    @Column(updatable = false)
    private UUID storeId;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "supplier_id")
    private Supplier supplier;
    @Enumerated(EnumType.STRING)
    private Status status = Status.DRAFT;
    private String supplierInvoiceNumber;
    private LocalDate orderedOn;
    private LocalDate expectedOn;
    private Instant receivedAt;
    private BigDecimal subtotal = BigDecimal.ZERO;
    private BigDecimal taxTotal = BigDecimal.ZERO;
    private BigDecimal grandTotal = BigDecimal.ZERO;
    private String notes;
    @OneToMany(mappedBy = "purchaseOrder", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<PurchaseOrderItem> items = new ArrayList<>();

    protected PurchaseOrder() {
    }

    public PurchaseOrder(String poNumber, UUID storeId) {
        this.poNumber = poNumber;
        this.storeId = storeId;
    }

    public void update(Supplier supplier, LocalDate expectedOn, String notes) {
        this.supplier = supplier;
        this.expectedOn = expectedOn;
        this.notes = notes;
    }

    /** Each line is rounded on its own, the way invoices add up. */
    public void recalculate() {
        subtotal = BigDecimal.ZERO;
        taxTotal = BigDecimal.ZERO;
        for (PurchaseOrderItem item : items) {
            BigDecimal line = item.getOrderedQuantity().multiply(item.getUnitCost()).setScale(2, RoundingMode.HALF_UP);
            subtotal = subtotal.add(line);
            taxTotal = taxTotal.add(line.multiply(item.getGstRate()).divide(HUNDRED, 2, RoundingMode.HALF_UP));
        }
        grandTotal = subtotal.add(taxTotal);
    }

    public void place(LocalDate today) {
        status = Status.ORDERED;
        orderedOn = today;
    }

    public void cancel() {
        status = Status.CANCELLED;
    }

    public void recordReceipt(String invoiceNumber, Instant now) {
        if (invoiceNumber != null) {
            supplierInvoiceNumber = invoiceNumber;
        }
        if (items.stream().allMatch(PurchaseOrderItem::isComplete)) {
            close(now);
        } else {
            status = Status.PARTIALLY_RECEIVED;
        }
    }

    public void close(Instant now) {
        status = Status.RECEIVED;
        receivedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public String getPoNumber() {
        return poNumber;
    }

    public Supplier getSupplier() {
        return supplier;
    }

    public Status getStatus() {
        return status;
    }

    public String getSupplierInvoiceNumber() {
        return supplierInvoiceNumber;
    }

    public LocalDate getOrderedOn() {
        return orderedOn;
    }

    public LocalDate getExpectedOn() {
        return expectedOn;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }

    public BigDecimal getSubtotal() {
        return subtotal;
    }

    public BigDecimal getTaxTotal() {
        return taxTotal;
    }

    public BigDecimal getGrandTotal() {
        return grandTotal;
    }

    public String getNotes() {
        return notes;
    }

    public List<PurchaseOrderItem> getItems() {
        return items;
    }
}
