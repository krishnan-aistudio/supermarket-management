package com.supermarket.platform.payment.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.supermarket.platform.payment.gateway.PaymentGateway.GatewayEvent;
import com.supermarket.platform.payment.gateway.PaymentGateway.GatewayPayment;
import com.supermarket.platform.payment.gateway.PaymentGateway.GatewayRefund;
import com.supermarket.platform.payment.gateway.PaymentGateway.PaymentState;
import com.supermarket.platform.payment.gateway.PaymentGateway.RefundState;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

/** Checks our side of Razorpay's API, as its documentation describes it. */
class RazorpayGatewayTest {

    private static final String API = "https://api.razorpay.com/v1";

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final RazorpayGateway gateway = new RazorpayGateway(builder,
            new RazorpayGateway.Settings("https://api.razorpay.com", "rzp_test_1", "key-secret", "hook-secret"), JsonMapper.builder().build());

    @Test
    void createsAnOrderInPaise() {
        server.expect(requestTo(API + "/orders")).andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Basic cnpwX3Rlc3RfMTprZXktc2VjcmV0"))
                .andExpect(content().json("{\"amount\": 50050, \"currency\": \"INR\", \"receipt\": \"r-1\"}"))
                .andRespond(withSuccess("{\"id\": \"order_1\", \"status\": \"created\"}", MediaType.APPLICATION_JSON));
        assertThat(gateway.createOrder(new BigDecimal("500.50"), "r-1")).isEqualTo("order_1");
        server.verify();
    }

    @Test
    void readsEveryAttemptToPay() {
        server.expect(requestTo(API + "/orders/order_1/payments")).andRespond(withSuccess("""
                {"entity": "collection", "count": 3, "items": [
                  {"id": "pay_1", "amount": 50050, "status": "failed"}, {"id": "pay_2", "amount": 50050, "status": "authorized"},
                  {"id": "pay_3", "amount": 50050, "status": "captured"}, {"id": "pay_4", "amount": 50050, "status": "refunded"}]}""",
                MediaType.APPLICATION_JSON));
        assertThat(gateway.payments("order_1")).extracting(GatewayPayment::state)
                .containsExactly(PaymentState.FAILED, PaymentState.AUTHORIZED, PaymentState.CAPTURED, PaymentState.CAPTURED);
    }

    @Test
    void refundsWithAKeySoThatARetryDoesNotPayTwice() {
        server.expect(requestTo(API + "/payments/pay_1/refund")).andExpect(method(HttpMethod.POST))
                .andExpect(header("X-Refund-Idempotency", "refund-0001")).andExpect(content().json("{\"amount\": 1200}"))
                .andRespond(withSuccess("{\"id\": \"rfnd_1\", \"status\": \"pending\"}", MediaType.APPLICATION_JSON));
        assertThat(gateway.refund("pay_1", new BigDecimal("12.00"), "refund-0001")).isEqualTo(new GatewayRefund("rfnd_1", RefundState.PENDING));
        server.verify();
    }

    @Test
    void tellsARefusalFromAFailureThatMayPass() {
        server.expect(requestTo(API + "/payments/pay_1/refund"))
                .andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON).body("{\"error\": {\"description\": \"fully refunded\"}}"));
        server.expect(requestTo(API + "/payments/pay_1/refund")).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        server.expect(requestTo(API + "/payments/pay_1/refund")).andRespond(withServerError());
        assertThat(refusedRefund()).isTrue();
        assertThat(refusedRefund()).isFalse();
        assertThat(refusedRefund()).isFalse();
    }

    private boolean refusedRefund() {
        try {
            gateway.refund("pay_1", BigDecimal.TEN, "refund-0001");
        } catch (GatewayException e) {
            return e.isRefused();
        }
        throw new AssertionError("expected an error");
    }

    @Test
    void believesOnlySignedPayments() throws Exception {
        String signature = hmac("order_1|pay_1", "key-secret");
        assertThat(gateway.isPaymentSignatureValid("order_1", "pay_1", signature)).isTrue();
        assertThat(gateway.isPaymentSignatureValid("order_2", "pay_1", signature)).isFalse();
        assertThat(gateway.isPaymentSignatureValid("order_1", "pay_1", "nonsense")).isFalse();
    }

    @Test
    void believesOnlySignedWebhooks() throws Exception {
        String body = """
                {"event": "payment.captured", "payload": {"payment": {"entity": {"id": "pay_1", "order_id": "order_1"}}}}""";
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        assertThat(gateway.readEvent(bytes, hmac(body, "hook-secret"))).isEqualTo(new GatewayEvent("payment.captured", "order_1", null));
        assertThat(gateway.readEvent(bytes, hmac(body, "key-secret"))).isNull();
        assertThat(gateway.readEvent((body + " ").getBytes(StandardCharsets.UTF_8), hmac(body, "hook-secret"))).isNull();
    }

    @Test
    void refusesToStartWithoutKeys() {
        assertThatThrownBy(() -> new RazorpayGateway(builder, new RazorpayGateway.Settings("https://x", "id", "secret", ""),
                JsonMapper.builder().build())).hasMessageContaining("RAZORPAY_WEBHOOK_SECRET");
    }

    /** Made without our own class, so that a mistake in it shows. */
    private static String hmac(String text, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(text.getBytes(StandardCharsets.UTF_8)));
    }
}
