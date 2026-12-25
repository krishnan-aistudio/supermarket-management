package com.supermarket.platform.order.application;

import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.order.domain.CustomerOrder;
import com.supermarket.platform.order.domain.CustomerOrder.PaymentStatus;
import com.supermarket.platform.order.domain.CustomerOrderRepository;
import com.supermarket.platform.order.domain.OrderStatus;
import com.supermarket.platform.payment.application.PaymentService;
import com.supermarket.platform.payment.application.PaymentService.PaymentSession;
import com.supermarket.platform.payment.application.RefundCompleted;
import com.supermarket.platform.payment.application.RefundService;
import com.supermarket.platform.payment.application.WebhookLog;
import com.supermarket.platform.payment.gateway.GatewayException;
import com.supermarket.platform.payment.gateway.PaymentGateway.GatewayEvent;
import com.supermarket.platform.payment.gateway.PaymentGateway.GatewayPayment;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Joins payments to orders. News of a payment comes from three sides: the app, the gateway's webhook and a job that asks.
 * None is believed: each only makes {@link #settle} ask the gateway itself, and that can run any number of times.
 */
@Service
public class OrderPaymentService {

    private static final Logger log = LoggerFactory.getLogger(OrderPaymentService.class);

    private final CustomerOrderRepository orders;
    private final OrderChanges changes;
    private final PaymentService payments;
    private final RefundService refunds;
    private final WebhookLog webhooks;
    private final TransactionTemplate transaction;
    private final Clock clock;

    OrderPaymentService(CustomerOrderRepository orders, OrderChanges changes, PaymentService payments, RefundService refunds,
                        WebhookLog webhooks, TransactionTemplate transaction, Clock clock) {
        this.orders = orders;
        this.changes = changes;
        this.payments = payments;
        this.refunds = refunds;
        this.webhooks = webhooks;
        this.transaction = transaction;
        this.clock = clock;
    }

    /** What the app needs to open the gateway's payment page. */
    public PaymentSession open(UUID userId, UUID orderId) {
        CustomerOrder order = own(userId, orderId);
        if (!order.isAwaitingPayment() || !clock.instant().isBefore(order.getPaymentDueAt())) {
            throw ApiException.conflict("NOT_PAYABLE", order.getPaymentStatus() == PaymentStatus.PAID
                    ? "This order is already paid." : "This order can no longer be paid. Please order again.");
        }
        return payments.open(orderId);
    }

    /** The app says that the customer has paid. If the gateway cannot be asked right now, the job finds out later. */
    public void confirm(UUID userId, UUID orderId, String providerPaymentId, String signature) {
        own(userId, orderId);
        if (!payments.isProofValid(orderId, providerPaymentId, signature)) {
            throw ApiException.badRequest("INVALID_PAYMENT_PROOF", "This payment could not be verified.");
        }
        try {
            settle(orderId);
        } catch (GatewayException e) {
            log.warn("Order {} says it is paid, but the gateway does not answer: {}", orderId, e.getMessage());
        }
    }

    /** @return false when the message was not signed by the gateway */
    public boolean receiveWebhook(String eventId, byte[] body, String signature) {
        Optional<GatewayEvent> read = webhooks.read(body, signature);
        if (read.isEmpty()) {
            return false;
        }
        GatewayEvent event = read.get();
        // A failure from here on is reported to the gateway, which then sends the message again.
        if (webhooks.start(eventId, event)) {
            if (event.orderId() != null) {
                payments.orderOf(event.orderId()).ifPresent(this::settle);
            }
            if (event.refundId() != null) {
                refunds.refresh(event.refundId());
            }
            webhooks.finish(eventId);
        }
        return true;
    }

    /** Looks for payments nobody told us about, and gives up on orders whose time has run out. */
    @Scheduled(fixedDelayString = "${app.checkout.unpaid-check-every}", initialDelayString = "${app.checkout.unpaid-check-every}")
    public void checkUnpaid() {
        for (UUID id : orders.findAwaitingPayment(clock.instant().minusSeconds(60), PageRequest.ofSize(200))) {
            attempt(id, () -> {
                if (!settle(id)) {
                    cancelIfOverdue(id);
                }
            });
        }
    }

    /** Someone may pay in the very moment their order is given up. They get their money back. */
    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT5M")
    public void checkGivenUp() {
        if (payments.isOnlinePossible()) {
            payments.recentlyGivenUp(Duration.ofDays(1)).forEach(id -> attempt(id, () -> settle(id)));
        }
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    void on(RefundCompleted refund) {
        changes.lock(refund.orderId()).setPaymentStatus(refund.full() ? PaymentStatus.REFUNDED : PaymentStatus.PARTIALLY_REFUNDED);
    }

    /** @return whether the order is paid */
    private boolean settle(UUID orderId) {
        Optional<GatewayPayment> paid = payments.findPaid(orderId);
        paid.ifPresent(payment -> transaction.executeWithoutResult(status -> {
            CustomerOrder order = changes.lock(orderId);
            if (!payments.recordPaid(orderId, payment)) {
                return;
            }
            order.setPaymentStatus(PaymentStatus.PAID);
            if (order.getStatus() == OrderStatus.CANCELLED) {
                refunds.request(orderId, refunds.refundable(orderId), "Paid after the order was cancelled", null);
            }
        }));
        return paid.isPresent();
    }

    private void cancelIfOverdue(UUID orderId) {
        transaction.executeWithoutResult(status -> {
            CustomerOrder order = changes.lock(orderId);
            if (order.isAwaitingPayment() && !clock.instant().isBefore(order.getPaymentDueAt())) {
                changes.cancel(order, "The payment did not arrive in time");
            }
        });
    }

    private void attempt(UUID orderId, Runnable work) {
        try {
            work.run();
        } catch (GatewayException e) {
            // Without an answer the order stays as it is: cancelling one that was paid would be worse than waiting.
            log.warn("The payment of order {} could not be checked: {}", orderId, e.getMessage());
        } catch (RuntimeException e) {
            log.error("The payment of order {} could not be settled", orderId, e);
        }
    }

    private CustomerOrder own(UUID userId, UUID orderId) {
        return orders.findByIdAndUserId(orderId, userId).orElseThrow(() -> ApiException.notFound("Order not found."));
    }
}
