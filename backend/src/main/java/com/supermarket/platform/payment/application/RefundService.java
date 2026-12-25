package com.supermarket.platform.payment.application;

import com.supermarket.platform.audit.application.AuditService;
import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.payment.domain.Payment;
import com.supermarket.platform.payment.domain.PaymentRepository;
import com.supermarket.platform.payment.domain.Refund;
import com.supermarket.platform.payment.domain.RefundRepository;
import com.supermarket.platform.payment.gateway.GatewayException;
import com.supermarket.platform.payment.gateway.PaymentGateway;
import com.supermarket.platform.payment.gateway.PaymentGateway.GatewayRefund;
import com.supermarket.platform.payment.gateway.PaymentGateway.RefundState;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Gives money back. A refund is first written down, in the same transaction as its cause, and then sent to the gateway by a
 * job. So a crash or a gateway that is down only delays it, and the refund's id stops the gateway from paying twice.
 */
@Service
public class RefundService {

    private static final Logger log = LoggerFactory.getLogger(RefundService.class);
    private static final Duration ASK_AGAIN_AFTER = Duration.ofHours(1);

    private final RefundRepository refunds;
    private final PaymentRepository payments;
    private final PaymentGateway gateway;
    private final TransactionTemplate transaction;
    private final ApplicationEventPublisher events;
    private final AuditService audit;
    private final Clock clock;

    RefundService(RefundRepository refunds, PaymentRepository payments, ObjectProvider<PaymentGateway> gateway,
                  TransactionTemplate transaction, ApplicationEventPublisher events, AuditService audit, Clock clock) {
        this.refunds = refunds;
        this.payments = payments;
        this.gateway = gateway.getIfAvailable();
        this.transaction = transaction;
        this.events = events;
        this.audit = audit;
        this.clock = clock;
    }

    /** What the customer has paid and not been promised back. */
    @Transactional(readOnly = true)
    public BigDecimal refundable(UUID orderId) {
        return payments.findByOrderId(orderId).filter(p -> p.getStatus() == Payment.Status.CAPTURED)
                .map(p -> p.getAmount().subtract(refunds.promised(p.getId()))).orElse(BigDecimal.ZERO);
    }

    @Transactional
    public Refund request(UUID orderId, BigDecimal amount, String reason, UUID issueId) {
        // The lock makes two refunds for one order wait for each other, so that together they never exceed the payment.
        Payment payment = payments.lockByOrderId(orderId).filter(p -> p.getStatus() == Payment.Status.CAPTURED)
                .orElseThrow(() -> ApiException.conflict("NOT_PAID", "This order has not been paid, so there is nothing to refund."));
        BigDecimal left = payment.getAmount().subtract(refunds.promised(payment.getId()));
        if (amount.compareTo(left) > 0) {
            throw ApiException.conflict("REFUND_TOO_LARGE", "At most ₹" + left.toPlainString() + " of this order can still be refunded.");
        }
        Refund refund = refunds.saveAndFlush(new Refund(payment, issueId, amount, reason));
        audit.success("REFUND_REQUESTED", "ORDER", orderId, Map.of("refundId", refund.getId(), "amount", amount));
        return refund;
    }

    @Transactional(readOnly = true)
    public List<Refund> of(UUID orderId) {
        return refunds.findByPaymentOrderIdOrderByCreatedAt(orderId);
    }

    @Transactional(readOnly = true)
    public Page<Refund> search(Refund.Status status, Pageable pageable) {
        return refunds.search(status, pageable);
    }

    /** Records that staff gave the money back themselves, for orders that were paid in cash. */
    @Transactional
    public Refund completeByHand(UUID refundId, String reference) {
        Refund refund = refunds.lock(refundId).orElseThrow(() -> ApiException.notFound("Refund not found."));
        if (refund.getPayment().getMethod().isOnline()) {
            throw ApiException.conflict("REFUND_IS_AUTOMATIC", "The payment gateway makes this refund. It cannot be marked by hand.");
        }
        if (!refund.isUnfinished()) {
            throw ApiException.conflict("REFUND_FINISHED", "This refund is already " + refund.getStatus().name().toLowerCase() + ".");
        }
        complete(refund);
        audit.success("REFUND_PAID_BY_HAND", "ORDER", refund.getPayment().getOrderId(),
                Map.of("refundId", refundId, "amount", refund.getAmount(), "reference", reference));
        return refund;
    }

    @Scheduled(fixedDelayString = "${app.payment.refund-check-every}", initialDelayString = "${app.payment.refund-check-every}")
    public void processDue() {
        if (gateway == null) {
            return;
        }
        for (UUID id : refunds.findDue(clock.instant().minus(ASK_AGAIN_AFTER), PageRequest.ofSize(50))) {
            try {
                process(id);
            } catch (GatewayException e) {
                log.warn("Refund {} has to wait: {}", id, e.getMessage());
            } catch (RuntimeException e) {
                // One refund that cannot be handled must not hold up the others.
                log.error("Refund {} could not be handled", id, e);
            }
        }
    }

    /** The gateway has news about a refund. Asks the gateway. */
    public void refresh(String providerRefundId) {
        refunds.findByProviderRefundId(providerRefundId).ifPresent(refund -> process(refund.getId()));
    }

    private void process(UUID id) {
        Refund refund = refunds.findWithPaymentById(id).orElseThrow();
        if (!refund.isUnfinished()) {
            return;
        }
        GatewayRefund reply;
        try {
            reply = refund.getProviderRefundId() == null
                    ? gateway.refund(refund.getPayment().getProviderPaymentId(), refund.getAmount(), id.toString())
                    : gateway.refund(refund.getProviderRefundId());
        } catch (GatewayException e) {
            if (!e.isRefused() || refund.getProviderRefundId() != null) {
                throw e;
            }
            log.error("The gateway refused refund {}. Staff must look into it: {}", id, e.getMessage());
            reply = new GatewayRefund(null, RefundState.FAILED);
        }
        GatewayRefund result = reply;
        transaction.executeWithoutResult(status -> record(id, result));
    }

    private void record(UUID id, GatewayRefund result) {
        Refund refund = refunds.lock(id).orElseThrow();
        if (!refund.isUnfinished()) {
            return;
        }
        if (refund.getProviderRefundId() == null && result.id() != null) {
            refund.sent(result.id());
        }
        switch (result.state()) {
            case PENDING -> refunds.markChecked(id, clock.instant());
            case PROCESSED -> complete(refund);
            case FAILED -> refund.fail(clock.instant());
        }
    }

    private void complete(Refund refund) {
        refund.complete(clock.instant());
        refunds.flush();
        Payment payment = refund.getPayment();
        events.publishEvent(new RefundCompleted(payment.getOrderId(), refunds.completed(payment.getId()).compareTo(payment.getAmount()) >= 0));
    }
}
