package com.supermarket.platform.payment.application;

import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.payment.domain.Payment;
import com.supermarket.platform.payment.domain.Payment.Method;
import com.supermarket.platform.payment.domain.Payment.Status;
import com.supermarket.platform.payment.domain.PaymentRepository;
import com.supermarket.platform.payment.gateway.GatewayException;
import com.supermarket.platform.payment.gateway.PaymentGateway;
import com.supermarket.platform.payment.gateway.PaymentGateway.GatewayPayment;
import com.supermarket.platform.payment.gateway.PaymentGateway.PaymentState;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.Assert;

/**
 * Payments for online orders. The order module decides what a payment means for an order; this one knows the money.
 * Methods that ask the gateway say so, and must be called outside a transaction.
 */
@Service
public class PaymentService {

    /** What an app needs to open the payment page. {@code amount} is in paise. */
    public record PaymentSession(String provider, String key, String providerOrderId, long amount, String currency, Method method) {
    }

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentRepository payments;
    private final PaymentGateway gateway;
    private final TransactionTemplate transaction;
    private final Clock clock;

    PaymentService(PaymentRepository payments, ObjectProvider<PaymentGateway> gateway, TransactionTemplate transaction, Clock clock,
                   @Value("${app.payment.provider}") String provider) {
        Assert.state(provider.equals("none") || gateway.getIfAvailable() != null,
                "PAYMENT_PROVIDER must be none or razorpay. The simulator works only in development.");
        this.payments = payments;
        this.gateway = gateway.getIfAvailable();
        this.transaction = transaction;
        this.clock = clock;
    }

    public boolean isOnlinePossible() {
        return gateway != null;
    }

    @Transactional
    public void create(UUID orderId, Method method, BigDecimal amount) {
        payments.save(new Payment(orderId, method, amount));
    }

    @Transactional(readOnly = true)
    public Optional<Payment> find(UUID orderId) {
        return payments.findByOrderId(orderId);
    }

    @Transactional(readOnly = true)
    public Optional<UUID> orderOf(String providerOrderId) {
        return payments.findByProviderOrderId(providerOrderId).map(Payment::getOrderId);
    }

    /** Asks the gateway to expect this payment, the first time. Paying again after a failure uses the same one. */
    public PaymentSession open(UUID orderId) {
        Payment payment = payments.findByOrderId(orderId).orElseThrow();
        String providerOrder = payment.getProviderOrderId();
        if (providerOrder == null) {
            String created;
            try {
                created = gateway().createOrder(payment.getAmount(), payment.getId().toString());
            } catch (GatewayException e) {
                log.error("No payment could be opened for order {}", orderId, e);
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PAYMENT_UNAVAILABLE",
                        "The payment service is not answering. Please try again in a moment.");
            }
            // When two requests get here together, both use what the first one saved.
            providerOrder = transaction.execute(status -> {
                Payment locked = payments.lockByOrderId(orderId).orElseThrow();
                if (locked.getProviderOrderId() == null) {
                    locked.setProviderOrder(gateway().name(), created);
                }
                return locked.getProviderOrderId();
            });
        }
        return new PaymentSession(gateway().name(), gateway().publicKey(), providerOrder, payment.getAmount().movePointRight(2).longValueExact(),
                "INR", payment.getMethod());
    }

    public boolean isProofValid(UUID orderId, String providerPaymentId, String signature) {
        Payment payment = payments.findByOrderId(orderId).orElseThrow();
        return payment.getProviderOrderId() != null
                && gateway().isPaymentSignatureValid(payment.getProviderOrderId(), providerPaymentId, signature);
    }

    /** Asks the gateway whether the money is there, and takes it if it is only set aside. */
    public Optional<GatewayPayment> findPaid(UUID orderId) {
        Payment payment = payments.findByOrderId(orderId).orElse(null);
        if (payment == null || payment.getProviderOrderId() == null) {
            return Optional.empty();
        }
        Optional<GatewayPayment> paid = captured(payment);
        if (paid.isPresent()) {
            return paid;
        }
        Optional<GatewayPayment> setAside = attempts(payment).stream().filter(p -> p.state() == PaymentState.AUTHORIZED).findFirst();
        if (setAside.isEmpty()) {
            return Optional.empty();
        }
        try {
            gateway().capture(setAside.get().id(), payment.getAmount());
        } catch (GatewayException e) {
            // Refused when someone else took it a moment ago. The next look tells.
            if (!e.isRefused()) {
                throw e;
            }
            log.warn("Payment {} was not captured: {}", setAside.get().id(), e.getMessage());
        }
        return captured(payment);
    }

    /** @return false when it was recorded already */
    @Transactional
    public boolean recordPaid(UUID orderId, GatewayPayment paid) {
        Payment payment = payments.lockByOrderId(orderId).orElseThrow();
        if (payment.getStatus() == Status.CAPTURED) {
            return false;
        }
        payment.capture(paid.id(), clock.instant());
        return true;
    }

    /** The delivery partner has been given the cash. */
    @Transactional
    public void recordCash(UUID orderId) {
        payments.lockByOrderId(orderId).ifPresent(payment -> payment.capture(null, clock.instant()));
    }

    /** Stops expecting a payment. Does nothing when it has been paid. */
    @Transactional
    public void giveUp(UUID orderId) {
        payments.lockByOrderId(orderId).filter(payment -> payment.getStatus() != Status.CAPTURED).ifPresent(Payment::cancel);
    }

    /** Changes what a customer will pay in cash. */
    @Transactional
    public void changeAmount(UUID orderId, BigDecimal amount) {
        payments.lockByOrderId(orderId).ifPresent(payment -> payment.setAmount(amount));
    }

    @Transactional(readOnly = true)
    public List<UUID> recentlyGivenUp(Duration age) {
        Instant since = clock.instant().minus(age);
        return payments.findCancelledSince(since);
    }

    private Optional<GatewayPayment> captured(Payment payment) {
        return attempts(payment).stream().filter(p -> p.state() == PaymentState.CAPTURED).findFirst();
    }

    /** Only attempts for the full amount count. */
    private List<GatewayPayment> attempts(Payment payment) {
        return gateway().payments(payment.getProviderOrderId()).stream()
                .filter(p -> p.amount().compareTo(payment.getAmount()) == 0).toList();
    }

    private PaymentGateway gateway() {
        if (gateway == null) {
            throw ApiException.conflict("ONLINE_PAYMENT_OFF", "Online payment is not available. Choose cash on delivery.");
        }
        return gateway;
    }
}
