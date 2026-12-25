package com.supermarket.platform.payment.gateway;

import java.math.BigDecimal;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** The company that moves the money. Every call but the signature checks goes over the network: never make one inside a transaction. */
public interface PaymentGateway {

    enum PaymentState { PENDING, AUTHORIZED, CAPTURED, FAILED }

    enum RefundState { PENDING, PROCESSED, FAILED }

    /** One attempt to pay. */
    record GatewayPayment(String id, PaymentState state, BigDecimal amount) {
    }

    record GatewayRefund(String id, RefundState state) {
    }

    /** News from the gateway. It says what to look at; the details are always fetched. */
    record GatewayEvent(String type, @Nullable String orderId, @Nullable String refundId) {
    }

    String name();

    /** What the apps need to open the gateway's payment page. Not a secret. */
    String publicKey();

    /** Announces an amount to be paid, and returns the gateway's id for it. */
    String createOrder(BigDecimal amount, String receipt);

    List<GatewayPayment> payments(String gatewayOrderId);

    /** Takes money that so far is only set aside. */
    void capture(String paymentId, BigDecimal amount);

    /** Whether the proof that an app received after paying is real. */
    boolean isPaymentSignatureValid(String gatewayOrderId, String paymentId, String signature);

    /** @param key the same key never refunds twice */
    GatewayRefund refund(String paymentId, BigDecimal amount, String key);

    GatewayRefund refund(String refundId);

    /** Reads a webhook, or returns null when it was not signed by the gateway. */
    @Nullable GatewayEvent readEvent(byte[] body, String signature);
}
