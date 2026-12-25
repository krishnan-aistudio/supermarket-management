package com.supermarket.platform.order.domain;

import com.supermarket.platform.common.persistence.AuditedEntity;
import com.supermarket.platform.delivery.domain.DeliveryType;
import com.supermarket.platform.payment.domain.Payment;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** An online order. */
@Entity
@Table(name = "customer_orders")
public class CustomerOrder extends AuditedEntity {

    public enum PaymentStatus { PENDING, PAID, FAILED, PARTIALLY_REFUNDED, REFUNDED }

    /** Copied from the address book, so that later edits there leave past orders alone. */
    @Embeddable
    public record Address(String recipientName, String recipientPhone, @Column(name = "address_line1") String line1,
                          @Column(name = "address_line2") String line2, String landmark, String city, String state,
                          @JdbcTypeCode(SqlTypes.CHAR) String pincode, BigDecimal latitude, BigDecimal longitude,
                          String deliveryInstructions) {
    }

    /** {@code slotId} and {@code date} are null for express delivery. */
    @Embeddable
    public record Delivery(@Enumerated(EnumType.STRING) @Column(name = "delivery_type") DeliveryType type,
                           @Column(name = "delivery_zone_id") UUID zoneId, @Column(name = "delivery_slot_id") UUID slotId,
                           @Column(name = "delivery_date") LocalDate date, @Column(name = "delivery_fee") BigDecimal fee,
                           @Column(name = "delivery_gst_rate") BigDecimal gstRate) {
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(updatable = false)
    private String orderNumber;
    @Column(updatable = false)
    private UUID storeId;
    @Column(updatable = false)
    private UUID userId;
    @Column(updatable = false)
    private String idempotencyKey;
    @Enumerated(EnumType.STRING)
    private OrderStatus status = OrderStatus.ORDER_PLACED;
    @Enumerated(EnumType.STRING)
    private Payment.Method paymentMethod;
    @Enumerated(EnumType.STRING)
    private PaymentStatus paymentStatus = PaymentStatus.PENDING;
    private Instant paymentDueAt;
    @Embedded
    private Address address;
    @Embedded
    private Delivery delivery;
    private UUID couponId;
    private BigDecimal itemsTotal;
    private BigDecimal discountTotal;
    private BigDecimal taxTotal;
    private BigDecimal grandTotal;
    private UUID packedBy;
    private Instant cancelledAt;
    private String cancellationReason;
    private Instant deliveredAt;
    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL)
    @OrderBy("productName, id")
    private List<OrderItem> items = new ArrayList<>();

    protected CustomerOrder() {
    }

    public CustomerOrder(String orderNumber, UUID storeId, UUID userId, String idempotencyKey, Payment.Method paymentMethod,
                         Address address, Delivery delivery, UUID couponId) {
        this.orderNumber = orderNumber;
        this.storeId = storeId;
        this.userId = userId;
        this.idempotencyKey = idempotencyKey;
        this.paymentMethod = paymentMethod;
        this.address = address;
        this.delivery = delivery;
        this.couponId = couponId;
    }

    public OrderItem addItem(UUID variantId, String productName, String variantName, String sku, String hsnCode, BigDecimal quantity,
                             BigDecimal mrp, BigDecimal unitPrice, BigDecimal gstRate, BigDecimal cessRate) {
        var item = new OrderItem(this, variantId, productName, variantName, sku, hsnCode, quantity, mrp, unitPrice, gstRate, cessRate);
        items.add(item);
        return item;
    }

    /** @param itemsTotal before the discount. The total to pay follows from it, the discount and the delivery fee */
    public void setTotals(BigDecimal itemsTotal, BigDecimal discountTotal, BigDecimal taxTotal) {
        this.itemsTotal = itemsTotal;
        this.discountTotal = discountTotal;
        this.taxTotal = taxTotal;
        this.grandTotal = itemsTotal.subtract(discountTotal).add(delivery.fee());
    }

    /** An online payment that has not arrived yet. Staff must not start on the order. */
    public boolean isAwaitingPayment() {
        return paymentStatus == PaymentStatus.PENDING && paymentMethod.isOnline() && status != OrderStatus.CANCELLED;
    }

    public void setStatus(OrderStatus status) {
        this.status = status;
    }

    public void setPaymentStatus(PaymentStatus paymentStatus) {
        this.paymentStatus = paymentStatus;
    }

    public void setPaymentDueAt(Instant paymentDueAt) {
        this.paymentDueAt = paymentDueAt;
    }

    public void setPackedBy(UUID packedBy) {
        this.packedBy = packedBy;
    }

    public void cancelled(Instant at, String reason) {
        this.cancelledAt = at;
        this.cancellationReason = reason;
    }

    public void setDeliveredAt(Instant deliveredAt) {
        this.deliveredAt = deliveredAt;
    }

    public UUID getId() {
        return id;
    }

    public String getOrderNumber() {
        return orderNumber;
    }

    public UUID getStoreId() {
        return storeId;
    }

    public UUID getUserId() {
        return userId;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public Payment.Method getPaymentMethod() {
        return paymentMethod;
    }

    public PaymentStatus getPaymentStatus() {
        return paymentStatus;
    }

    public Instant getPaymentDueAt() {
        return paymentDueAt;
    }

    public Address getAddress() {
        return address;
    }

    public Delivery getDelivery() {
        return delivery;
    }

    public UUID getCouponId() {
        return couponId;
    }

    public BigDecimal getItemsTotal() {
        return itemsTotal;
    }

    public BigDecimal getDiscountTotal() {
        return discountTotal;
    }

    public BigDecimal getTaxTotal() {
        return taxTotal;
    }

    public BigDecimal getGrandTotal() {
        return grandTotal;
    }

    public UUID getPackedBy() {
        return packedBy;
    }

    public String getCancellationReason() {
        return cancellationReason;
    }

    public Instant getDeliveredAt() {
        return deliveredAt;
    }

    public List<OrderItem> getItems() {
        return items;
    }
}
