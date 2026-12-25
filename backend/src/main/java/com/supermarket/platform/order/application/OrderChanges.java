package com.supermarket.platform.order.application;

import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.common.web.CurrentUser;
import com.supermarket.platform.delivery.application.SlotService;
import com.supermarket.platform.inventory.application.StockService;
import com.supermarket.platform.inventory.domain.StockMovement.Reference;
import com.supermarket.platform.marketing.application.CouponService;
import com.supermarket.platform.order.domain.CustomerOrder;
import com.supermarket.platform.order.domain.CustomerOrder.PaymentStatus;
import com.supermarket.platform.order.domain.CustomerOrderRepository;
import com.supermarket.platform.order.domain.OrderItem;
import com.supermarket.platform.order.domain.OrderStatus;
import com.supermarket.platform.payment.application.PaymentService;
import com.supermarket.platform.payment.application.RefundService;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** The changes to an order that customers, staff and jobs share. Each belongs to a transaction that has locked the order. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class OrderChanges {

    private final CustomerOrderRepository orders;
    private final StockService stock;
    private final SlotService slots;
    private final CouponService coupons;
    private final PaymentService payments;
    private final RefundService refunds;
    private final ApplicationEventPublisher events;
    private final JdbcClient jdbc;
    private final Clock clock;

    OrderChanges(CustomerOrderRepository orders, StockService stock, SlotService slots, CouponService coupons, PaymentService payments,
                 RefundService refunds, ApplicationEventPublisher events, JdbcClient jdbc, Clock clock) {
        this.orders = orders;
        this.stock = stock;
        this.slots = slots;
        this.coupons = coupons;
        this.payments = payments;
        this.refunds = refunds;
        this.events = events;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    CustomerOrder lock(UUID id) {
        return orders.lock(id).orElseThrow(() -> ApiException.notFound("Order not found."));
    }

    void moveTo(CustomerOrder order, OrderStatus status, String note) {
        if (!order.getStatus().next().contains(status)) {
            throw ApiException.conflict("WRONG_ORDER_STATUS", "This order is " + words(order.getStatus()) + ", so it cannot become "
                    + words(status) + ".");
        }
        OrderStatus before = order.getStatus();
        recordStatus(order.getId(), before, status, note);
        order.setStatus(status);
        events.publishEvent(new OrderStatusChanged(order.getId(), order.getUserId(), order.getOrderNumber(), before, status, note));
    }

    void recordStatus(UUID orderId, OrderStatus from, OrderStatus to, String note) {
        jdbc.sql("""
                insert into order_status_history (order_id, from_status, to_status, note, created_at, created_by)
                values (:order, :from, :to, :note, :at, :by)""")
                .param("order", orderId).param("from", from == null ? null : from.name()).param("to", to.name()).param("note", note)
                .param("at", Timestamp.from(clock.instant())).param("by", CurrentUser.idIfPresent().orElse(null)).update();
    }

    /** Puts back everything the order held: its stock, delivery slot and coupon, and any money. */
    void cancel(CustomerOrder order, String reason) {
        boolean onShelf = order.getStatus().isBeforePacking();
        moveTo(order, OrderStatus.CANCELLED, reason);
        order.cancelled(clock.instant(), reason);
        if (order.getCouponId() != null) {
            coupons.giveBack(order.getCouponId(), order.getId());
        }
        if (order.getDelivery().slotId() != null) {
            slots.release(order.getDelivery().slotId(), order.getDelivery().date());
        }
        if (onShelf) {
            inStockOrder(order).forEach(item -> stock.release(item.getVariantId(), item.getQuantity(), reference(order)));
        } else {
            stock.returnSold(reference(order), "Order " + order.getOrderNumber() + " cancelled");
        }
        BigDecimal paid = refunds.refundable(order.getId());
        if (paid.signum() > 0) {
            refunds.request(order.getId(), paid, "Order cancelled", null);
        } else {
            payments.giveUp(order.getId());
            if (order.getPaymentMethod().isOnline() && order.getPaymentStatus() == PaymentStatus.PENDING) {
                order.setPaymentStatus(PaymentStatus.FAILED);
            }
        }
    }

    /** Always in the same order, so that two orders for the same products cannot block each other. */
    static List<OrderItem> inStockOrder(CustomerOrder order) {
        return order.getItems().stream().sorted(Comparator.comparing(OrderItem::getVariantId)).toList();
    }

    static Reference reference(CustomerOrder order) {
        return new Reference("CUSTOMER_ORDER", order.getId());
    }

    static String words(OrderStatus status) {
        return status.name().toLowerCase().replace('_', ' ');
    }
}
