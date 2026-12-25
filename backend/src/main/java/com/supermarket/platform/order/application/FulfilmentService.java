package com.supermarket.platform.order.application;

import com.supermarket.platform.audit.application.AuditService;
import com.supermarket.platform.cart.application.Pricing;
import com.supermarket.platform.cart.application.Pricing.Tax;
import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.common.web.CurrentUser;
import com.supermarket.platform.inventory.application.StockService;
import com.supermarket.platform.order.domain.CustomerOrder;
import com.supermarket.platform.order.domain.CustomerOrder.PaymentStatus;
import com.supermarket.platform.order.domain.OrderItem;
import com.supermarket.platform.order.domain.OrderStatus;
import com.supermarket.platform.payment.application.PaymentService;
import com.supermarket.platform.payment.application.RefundService;
import com.supermarket.platform.payment.domain.Payment;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What staff do with an order, from confirming it to handing it over. */
@Service
public class FulfilmentService {

    private final OrderChanges changes;
    private final InvoiceService invoices;
    private final StockService stock;
    private final PaymentService payments;
    private final RefundService refunds;
    private final AuditService audit;
    private final Clock clock;

    FulfilmentService(OrderChanges changes, InvoiceService invoices, StockService stock, PaymentService payments, RefundService refunds,
                      AuditService audit, Clock clock) {
        this.changes = changes;
        this.invoices = invoices;
        this.stock = stock;
        this.payments = payments;
        this.refunds = refunds;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public void confirm(UUID orderId) {
        CustomerOrder order = changes.lock(orderId);
        if (order.isAwaitingPayment()) {
            throw ApiException.conflict("AWAITING_PAYMENT", "The customer has not paid yet.");
        }
        move(order, OrderStatus.ORDER_CONFIRMED, null);
    }

    @Transactional
    public void cancel(UUID orderId, String reason) {
        CustomerOrder order = changes.lock(orderId);
        changes.cancel(order, reason);
        audit.success("ORDER_CANCELLED", "ORDER", orderId, Map.of("number", order.getOrderNumber(), "reason", reason));
    }

    @Transactional
    public void startPicking(UUID orderId) {
        CustomerOrder order = changes.lock(orderId);
        move(order, OrderStatus.PICKING_IN_PROGRESS, null);
        order.setPackedBy(CurrentUser.get().id());
    }

    /**
     * Takes the goods out of stock. The customer does not pay for what is missing: an online payment is refunded in part, and
     * the cash to collect goes down.
     *
     * @param picked how many of an item there really were, by item id. Items not mentioned are complete
     */
    @Transactional
    public void pack(UUID orderId, Map<UUID, BigDecimal> picked) {
        CustomerOrder order = changes.lock(orderId);
        move(order, OrderStatus.PACKED, null);
        if (!order.getItems().stream().map(OrderItem::getId).toList().containsAll(picked.keySet())) {
            throw ApiException.badRequest("UNKNOWN_ITEM", "One of these items is not in the order.");
        }
        for (OrderItem item : OrderChanges.inStockOrder(order)) {
            BigDecimal quantity = picked.getOrDefault(item.getId(), item.getQuantity());
            if (quantity.compareTo(item.getQuantity()) > 0) {
                throw ApiException.badRequest("TOO_MANY_PICKED", "Only " + item.getQuantity().stripTrailingZeros().toPlainString() + " of "
                        + item.getProductName() + " were ordered.");
            }
            stock.sellReserved(item.getVariantId(), item.getQuantity(), quantity, OrderChanges.reference(order));
            item.setPickedQuantity(quantity);
        }
        if (order.getItems().stream().allMatch(item -> item.getPickedQuantity().signum() == 0)) {
            throw ApiException.conflict("NOTHING_PICKED", "None of the products are there. Cancel the order instead.");
        }
        if (order.getItems().stream().anyMatch(item -> item.getPickedQuantity().compareTo(item.getQuantity()) < 0)) {
            chargeOnlyForPicked(order);
        }
    }

    @Transactional
    public void ready(UUID orderId) {
        move(changes.lock(orderId), OrderStatus.READY_FOR_DISPATCH, null);
    }

    /**
     * Steps outside the store. In Phase 4 the delivery partner's app reports these; staff can always do it for them.
     *
     * @param restock for RETURNED: whether the goods are fit to be sold again
     */
    @Transactional
    public void reportDelivery(UUID orderId, OrderStatus status, String note, boolean restock) {
        CustomerOrder order = changes.lock(orderId);
        move(order, status, note);
        if (status.hasLeftStore()) {
            invoices.issue(order);
        }
        if (status == OrderStatus.DELIVERED) {
            order.setDeliveredAt(clock.instant());
            if (order.getPaymentMethod() == Payment.Method.COD) {
                payments.recordCash(orderId);
                order.setPaymentStatus(PaymentStatus.PAID);
            }
        }
        if (status == OrderStatus.RETURNED) {
            if (restock) {
                stock.returnSold(OrderChanges.reference(order), "Order " + order.getOrderNumber() + " returned");
            }
            if (order.getPaymentMethod() == Payment.Method.COD) {
                payments.giveUp(orderId);
            }
        }
    }

    private void move(CustomerOrder order, OrderStatus status, String note) {
        changes.moveTo(order, status, note);
        audit.success("ORDER_STATUS_CHANGED", "ORDER", order.getId(), Map.of("number", order.getOrderNumber(), "status", status.name()));
    }

    private void chargeOnlyForPicked(CustomerOrder order) {
        BigDecimal before = order.getGrandTotal();
        BigDecimal items = Pricing.ZERO;
        BigDecimal discounts = Pricing.ZERO;
        BigDecimal taxes = Pricing.taxInside(order.getDelivery().fee(), order.getDelivery().gstRate(), BigDecimal.ZERO).tax();
        for (OrderItem item : order.getItems()) {
            BigDecimal gross = Pricing.times(item.getUnitPrice(), item.getPickedQuantity());
            // The discount that belonged to the missing part goes with it.
            BigDecimal discount = item.getDiscount().multiply(item.getPickedQuantity())
                    .divide(item.getQuantity(), 2, RoundingMode.HALF_UP).min(gross);
            Tax tax = Pricing.taxInside(gross.subtract(discount), item.getGstRate(), item.getCessRate());
            item.setAmounts(discount, tax.tax(), tax.cess(), gross.subtract(discount));
            items = items.add(gross);
            discounts = discounts.add(discount);
            taxes = taxes.add(tax.tax()).add(tax.cess());
        }
        order.setTotals(items, discounts, taxes);
        BigDecimal less = before.subtract(order.getGrandTotal());
        if (less.signum() == 0) {
            return;
        }
        if (order.getPaymentStatus() == PaymentStatus.PAID) {
            refunds.request(order.getId(), less, "Some products were not available", null);
        } else if (order.getGrandTotal().signum() == 0) {
            payments.giveUp(order.getId());
            order.setPaymentStatus(PaymentStatus.PAID);
        } else {
            payments.changeAmount(order.getId(), order.getGrandTotal());
        }
    }
}
