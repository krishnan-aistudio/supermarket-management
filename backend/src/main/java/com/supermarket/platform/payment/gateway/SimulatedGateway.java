package com.supermarket.platform.payment.gateway;

import com.supermarket.platform.common.error.ApiException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * For development: a gateway that moves no money, so that paying can be tried without an account. It forgets everything when
 * the API stops. Does not exist in production, where the API refuses to start with it.
 */
@Component
@Profile("!prod")
@ConditionalOnProperty(name = "app.payment.provider", havingValue = "simulator")
public class SimulatedGateway implements PaymentGateway {

    /** What a real gateway's payment page hands to the app. */
    public record Receipt(String paymentId, String signature) {
    }

    private static final Logger log = LoggerFactory.getLogger(SimulatedGateway.class);

    private final Map<String, BigDecimal> orders = new ConcurrentHashMap<>();
    private final Map<String, List<GatewayPayment>> payments = new ConcurrentHashMap<>();
    private final Map<String, GatewayRefund> refunds = new ConcurrentHashMap<>();
    private final String secret;

    SimulatedGateway(@Value("${app.auth.jwt.secret}") String secret) {
        this.secret = "simulated-payments:" + secret;
        log.warn("DEVELOPMENT ONLY - online payments are simulated and move no money");
    }

    /** Pays, or tries to and fails. */
    public Receipt pay(String gatewayOrderId, boolean succeed) {
        BigDecimal amount = orders.get(gatewayOrderId);
        if (amount == null) {
            throw ApiException.notFound("The simulator does not know this payment. It forgets them when the API restarts.");
        }
        String id = "simpay_" + UUID.randomUUID();
        payments.computeIfAbsent(gatewayOrderId, key -> new CopyOnWriteArrayList<>())
                .add(new GatewayPayment(id, succeed ? PaymentState.AUTHORIZED : PaymentState.FAILED, amount));
        if (!succeed) {
            throw ApiException.conflict("PAYMENT_FAILED", "The bank declined this payment. No money was taken.");
        }
        return new Receipt(id, Signatures.sign(Signatures.payment(gatewayOrderId, id), secret));
    }

    /** Signs a webhook the way this gateway would. */
    public String signEvent(String body) {
        return Signatures.sign(body.getBytes(StandardCharsets.UTF_8), secret);
    }

    @Override
    public String name() {
        return "SIMULATOR";
    }

    @Override
    public String publicKey() {
        return "simulator";
    }

    @Override
    public String createOrder(BigDecimal amount, String receipt) {
        String id = "simorder_" + UUID.randomUUID();
        orders.put(id, amount);
        return id;
    }

    @Override
    public List<GatewayPayment> payments(String gatewayOrderId) {
        return new ArrayList<>(payments.getOrDefault(gatewayOrderId, List.of()));
    }

    @Override
    public void capture(String paymentId, BigDecimal amount) {
        payments.values().forEach(attempts -> attempts.replaceAll(
                p -> p.id().equals(paymentId) ? new GatewayPayment(p.id(), PaymentState.CAPTURED, p.amount()) : p));
    }

    @Override
    public boolean isPaymentSignatureValid(String gatewayOrderId, String paymentId, String signature) {
        return Signatures.matches(Signatures.payment(gatewayOrderId, paymentId), secret, signature);
    }

    @Override
    public GatewayRefund refund(String paymentId, BigDecimal amount, String key) {
        return refunds.computeIfAbsent(key, k -> new GatewayRefund("simrefund_" + k, RefundState.PROCESSED));
    }

    @Override
    public GatewayRefund refund(String refundId) {
        return new GatewayRefund(refundId, RefundState.PROCESSED);
    }

    /** The simulator's events are just a type and an order, as in {@code payment.captured simorder_1}. */
    @Override
    public GatewayEvent readEvent(byte[] body, String signature) {
        if (!Signatures.matches(body, secret, signature)) {
            return null;
        }
        String[] parts = new String(body, StandardCharsets.UTF_8).split(" ");
        return new GatewayEvent(parts[0], parts[1], null);
    }
}
