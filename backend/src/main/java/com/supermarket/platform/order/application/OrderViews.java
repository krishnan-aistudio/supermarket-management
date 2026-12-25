package com.supermarket.platform.order.application;

import com.supermarket.platform.cart.application.CartViews.TaxView;
import com.supermarket.platform.customer.domain.CustomerProfile.SubstitutionPolicy;
import com.supermarket.platform.delivery.domain.DeliveryType;
import com.supermarket.platform.media.ImageStore.ImageUrls;
import com.supermarket.platform.order.domain.CustomerOrder.PaymentStatus;
import com.supermarket.platform.order.domain.OrderIssue;
import com.supermarket.platform.order.domain.OrderStatus;
import com.supermarket.platform.payment.domain.Payment;
import com.supermarket.platform.payment.domain.Refund;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public final class OrderViews {

    private OrderViews() {
    }

    @Schema(description = "An order in a list")
    public record OrderSummary(UUID id, String orderNumber, Instant placedAt, OrderStatus status, Payment.Method paymentMethod,
                               PaymentStatus paymentStatus, @Schema(description = "Online payment has not arrived yet") boolean awaitingPayment,
                               BigDecimal total, int itemCount, List<ItemPreview> preview) {
    }

    @Schema(description = "One of the first few products of an order")
    public record ItemPreview(String name, @Nullable ImageUrls image) {
    }

    public record OrderLine(UUID id, UUID variantId, @Schema(description = "For a link to the product, while it is sold") @Nullable String slug,
                            String name, String variantName, String sku, @Nullable ImageUrls image, BigDecimal quantity,
                            @Schema(description = "What was really there when it was packed") @Nullable BigDecimal pickedQuantity,
                            BigDecimal mrp, BigDecimal unitPrice, BigDecimal discount, BigDecimal lineTotal) {
    }

    public record DeliveryAddress(String recipientName, String recipientPhone, String line1, @Nullable String line2,
                                  @Nullable String landmark, String city, String state, String pincode, @Nullable BigDecimal latitude,
                                  @Nullable BigDecimal longitude, @Nullable String deliveryInstructions) {
    }

    @Schema(description = "Express orders have no date and times")
    public record DeliveryTime(DeliveryType type, @Nullable LocalDate date, @Schema(type = "string") @Nullable LocalTime startsAt,
                               @Schema(type = "string") @Nullable LocalTime endsAt) {
    }

    public record TimelineEntry(OrderStatus status, Instant at, @Nullable String note) {
    }

    public record RefundView(UUID id, BigDecimal amount, String reason, Refund.Status status, Instant requestedAt, @Nullable Instant finishedAt) {
    }

    public record IssueView(UUID id, UUID itemId, String itemName, OrderIssue.Type type, BigDecimal quantity, @Nullable String description,
                            @Nullable ImageUrls photo, OrderIssue.Status status, @Nullable String resolution, Instant reportedAt) {
    }

    public record OrderDetail(UUID id, String orderNumber, Instant placedAt, OrderStatus status, Payment.Method paymentMethod,
                              PaymentStatus paymentStatus,
                              @Schema(description = "Until when the customer can still pay. Only while a payment is awaited.")
                              @Nullable Instant payBefore,
                              DeliveryTime delivery, DeliveryAddress address, List<OrderLine> items, BigDecimal itemsTotal, BigDecimal discount,
                              @Nullable String couponCode, BigDecimal deliveryFee, List<TaxView> taxes, BigDecimal taxTotal, BigDecimal total,
                              List<TimelineEntry> timeline, List<RefundView> refunds, List<IssueView> issues,
                              @Schema(description = "There once the order has left the store") @Nullable String invoiceNumber,
                              @Nullable String cancellationReason, boolean canCancel, boolean canReportIssue) {
    }

    public record StaffOrderSummary(OrderSummary order, String customerName, String customerPhone, String pincode, DeliveryTime delivery) {
    }

    @Schema(description = "An order with what staff need to handle it")
    public record StaffOrderDetail(OrderDetail order, @Nullable String customerName, String customerPhone, SubstitutionPolicy substitutionPolicy,
                                   List<String> allergies, @Nullable String packedBy, Set<OrderStatus> nextStatuses,
                                   @Schema(description = "The most that can still be refunded") BigDecimal refundable) {
    }

    public record StaffIssue(IssueView issue, UUID orderId, String orderNumber,
                             @Schema(description = "What the customer paid for these products") BigDecimal worth) {
    }
}
