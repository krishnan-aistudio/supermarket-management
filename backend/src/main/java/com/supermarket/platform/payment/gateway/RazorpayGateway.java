package com.supermarket.platform.payment.gateway;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Takes payments through Razorpay. Its API counts in paise. */
@Component
@ConditionalOnProperty(name = "app.payment.provider", havingValue = "razorpay")
class RazorpayGateway implements PaymentGateway {

    @ConfigurationProperties("app.payment.razorpay")
    record Settings(String baseUrl, String keyId, String keySecret, String webhookSecret) {
    }

    private final Settings settings;
    private final RestClient client;
    private final ObjectMapper json;

    RazorpayGateway(RestClient.Builder builder, Settings settings, ObjectMapper json) {
        Assert.hasText(settings.keyId(), "RAZORPAY_KEY_ID must be set when PAYMENT_PROVIDER is razorpay");
        Assert.hasText(settings.keySecret(), "RAZORPAY_KEY_SECRET must be set when PAYMENT_PROVIDER is razorpay");
        Assert.hasText(settings.webhookSecret(), "RAZORPAY_WEBHOOK_SECRET must be set when PAYMENT_PROVIDER is razorpay");
        this.settings = settings;
        this.json = json;
        this.client = builder.baseUrl(settings.baseUrl())
                .defaultHeaders(headers -> headers.setBasicAuth(settings.keyId(), settings.keySecret())).build();
    }

    @Override
    public String name() {
        return "RAZORPAY";
    }

    @Override
    public String publicKey() {
        return settings.keyId();
    }

    @Override
    public String createOrder(BigDecimal amount, String receipt) {
        return call(() -> client.post().uri("/v1/orders").contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("amount", paise(amount), "currency", "INR", "receipt", receipt))
                .retrieve().body(JsonNode.class)).path("id").asString();
    }

    @Override
    public List<GatewayPayment> payments(String gatewayOrderId) {
        JsonNode reply = call(() -> client.get().uri("/v1/orders/{id}/payments", gatewayOrderId).retrieve().body(JsonNode.class));
        return reply.path("items").valueStream().map(item -> new GatewayPayment(item.path("id").asString(),
                switch (item.path("status").asString()) {
                    // A refunded payment was captured first. Our own refunds say how much went back.
                    case "captured", "refunded" -> PaymentState.CAPTURED;
                    case "authorized" -> PaymentState.AUTHORIZED;
                    case "failed" -> PaymentState.FAILED;
                    default -> PaymentState.PENDING;
                }, BigDecimal.valueOf(item.path("amount").asLong(), 2))).toList();
    }

    @Override
    public void capture(String paymentId, BigDecimal amount) {
        call(() -> client.post().uri("/v1/payments/{id}/capture", paymentId).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("amount", paise(amount), "currency", "INR")).retrieve().body(JsonNode.class));
    }

    @Override
    public boolean isPaymentSignatureValid(String gatewayOrderId, String paymentId, String signature) {
        return Signatures.matches(Signatures.payment(gatewayOrderId, paymentId), settings.keySecret(), signature);
    }

    @Override
    public GatewayRefund refund(String paymentId, BigDecimal amount, String key) {
        return toRefund(call(() -> client.post().uri("/v1/payments/{id}/refund", paymentId).contentType(MediaType.APPLICATION_JSON)
                .header("X-Refund-Idempotency", key)
                .body(Map.of("amount", paise(amount), "receipt", key)).retrieve().body(JsonNode.class)));
    }

    @Override
    public GatewayRefund refund(String refundId) {
        return toRefund(call(() -> client.get().uri("/v1/refunds/{id}", refundId).retrieve().body(JsonNode.class)));
    }

    @Override
    public GatewayEvent readEvent(byte[] body, String signature) {
        if (!Signatures.matches(body, settings.webhookSecret(), signature)) {
            return null;
        }
        try {
            JsonNode event = json.readTree(body);
            JsonNode payload = event.path("payload");
            return new GatewayEvent(event.path("event").asString(), text(payload.at("/payment/entity/order_id")),
                    text(payload.at("/refund/entity/id")));
        } catch (JacksonException e) {
            throw new GatewayException("Razorpay signed something that is not JSON", true);
        }
    }

    private static GatewayRefund toRefund(JsonNode reply) {
        return new GatewayRefund(reply.path("id").asString(), switch (reply.path("status").asString()) {
            case "processed" -> RefundState.PROCESSED;
            case "failed" -> RefundState.FAILED;
            default -> RefundState.PENDING;
        });
    }

    private JsonNode call(Supplier<JsonNode> request) {
        try {
            JsonNode reply = request.get();
            if (reply == null) {
                throw new GatewayException("Razorpay sent an empty reply", false);
            }
            return reply;
        } catch (HttpClientErrorException e) {
            // 409 means that the same request is still being worked on, and 429 that we ask too often.
            int status = e.getStatusCode().value();
            throw new GatewayException("Razorpay answered " + status + ": " + e.getResponseBodyAsString(),
                    status == 400 || status == 404);
        } catch (RestClientException e) {
            throw new GatewayException("Razorpay request failed: " + e.getMessage(), false);
        }
    }

    private static String text(JsonNode node) {
        return node.isString() ? node.asString() : null;
    }

    private static long paise(BigDecimal rupees) {
        return rupees.setScale(2, RoundingMode.UNNECESSARY).unscaledValue().longValueExact();
    }
}
