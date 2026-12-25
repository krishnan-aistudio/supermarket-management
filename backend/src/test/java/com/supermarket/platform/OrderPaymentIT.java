package com.supermarket.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

class OrderPaymentIT extends OrderFixture {

    @Test
    void paysOnline() {
        Shopper asha = shopperInNewZone();
        Reply order = order(asha, "UPI", goods(200, 9), 1);
        String id = order.text("/id");
        assertThat(order.body().hasNonNull("payBefore")).isTrue();
        assertThat(staff(id, "confirm").code()).isEqualTo("AWAITING_PAYMENT");

        Reply session = post("/orders/" + id + "/payment", asha.token(), null);
        assertThat(session.number("/amount")).isEqualTo(23000);
        assertThat(session.text("/method")).isEqualTo("UPI");
        // Trying again uses the same payment.
        assertThat(post("/orders/" + id + "/payment", asha.token(), null).text("/providerOrderId")).isEqualTo(session.text("/providerOrderId"));

        Reply paid = pay(asha, id);
        assertThat(paid.text("/paymentStatus")).isEqualTo("PAID");
        assertThat(paid.body().hasNonNull("payBefore")).isFalse();
        assertThat(post("/orders/" + id + "/payment", asha.token(), null).code()).isEqualTo("NOT_PAYABLE");
        assertThat(staff(id, "confirm").status()).isEqualTo(200);
    }

    @Test
    void aFailedPaymentCanBeTriedAgain() {
        Shopper asha = shopperInNewZone();
        String id = order(asha, "CARD", goods(200, 9), 1).text("/id");
        String gatewayOrder = post("/orders/" + id + "/payment", asha.token(), null).text("/providerOrderId");
        assertThat(post("/payments/simulator/" + gatewayOrder, asha.token(), Map.of("succeed", false)).code()).isEqualTo("PAYMENT_FAILED");
        assertThat(refresh(asha, id).text("/paymentStatus")).isEqualTo("PENDING");
        assertThat(pay(asha, id).text("/paymentStatus")).isEqualTo("PAID");
    }

    @Test
    void aForgedProofIsRefused() {
        Shopper asha = shopperInNewZone();
        String rice = goods(200, 9);
        String first = order(asha, "UPI", rice, 1).text("/id");
        Reply receipt = payAtGateway(asha, first);
        String second = order(asha, "UPI", rice, 1).text("/id");
        post("/orders/" + second + "/payment", asha.token(), null);
        // The proof of one order does not pay for another.
        Reply forged = post("/orders/" + second + "/payment/confirm", asha.token(),
                Map.of("paymentId", receipt.text("/paymentId"), "signature", receipt.text("/signature")));
        assertThat(forged.code()).isEqualTo("INVALID_PAYMENT_PROOF");
        assertThat(refresh(asha, second).text("/paymentStatus")).isEqualTo("PENDING");
    }

    @Test
    void theWebhookFindsAPaymentTheAppNeverReported() throws Exception {
        Shopper asha = shopperInNewZone();
        String id = order(asha, "UPI", goods(200, 9), 1).text("/id");
        payAtGateway(asha, id);
        String event = "payment.captured " + jdbc.queryForObject("select provider_order_id from payments where order_id = ?::uuid", String.class, id);

        assertThat(webhook("e-" + tag(), event, "forged")).isEqualTo(401);
        assertThat(refresh(asha, id).text("/paymentStatus")).isEqualTo("PENDING");

        String eventId = "e-" + tag();
        assertThat(webhook(eventId, event, simulator.signEvent(event))).isEqualTo(200);
        assertThat(refresh(asha, id).text("/paymentStatus")).isEqualTo("PAID");
        assertThat(webhook(eventId, event, simulator.signEvent(event))).isEqualTo(200);
        assertThat(jdbc.queryForObject("select count(*) from payment_webhook_events where event_id = ?", Integer.class, eventId)).isEqualTo(1);
        assertThat(webhook("e-" + tag(), "payment.captured unknown", simulator.signEvent("payment.captured unknown"))).isEqualTo(200);
    }

    private int webhook(String eventId, String body, String signature) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.post("/api/v1/payments/webhook").header("X-Razorpay-Event-Id", eventId).header("X-Razorpay-Signature", signature)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse().getStatus();
    }

    @Test
    void theJobFindsForgottenPaymentsAndGivesUpOnUnpaidOrders() {
        Shopper asha = shopperInNewZone();
        String rice = goods(200, 9);
        String paid = order(asha, "UPI", rice, 1).text("/id");
        payAtGateway(asha, paid);
        String unpaid = order(asha, "UPI", rice, 2).text("/id");
        String fresh = order(asha, "UPI", rice, 3).text("/id");
        overdue(paid);
        overdue(unpaid);

        assertThat(post("/orders/" + unpaid + "/payment", asha.token(), null).code()).isEqualTo("NOT_PAYABLE");
        orderPayments.checkUnpaid();
        assertThat(refresh(asha, paid).text("/paymentStatus")).isEqualTo("PAID");
        assertThat(refresh(asha, unpaid).text("/status")).isEqualTo("CANCELLED");
        assertThat(refresh(asha, unpaid).text("/paymentStatus")).isEqualTo("FAILED");
        assertThat(refresh(asha, fresh).text("/status")).isEqualTo("ORDER_PLACED");
        assertThat(reserved(rice)).isEqualTo(4);
    }

    private void overdue(String orderId) {
        jdbc.update("update customer_orders set created_at = now() - interval '20 minutes', payment_due_at = now() - interval '5 minutes' where id = ?::uuid",
                orderId);
    }

    @Test
    void moneyThatArrivesAfterCancellingGoesBack() {
        Shopper asha = shopperInNewZone();
        String id = order(asha, "UPI", goods(200, 9), 1).text("/id");
        payAtGateway(asha, id);
        assertThat(post("/orders/" + id + "/cancel", asha.token(), Map.of("reason", "Too slow")).text("/status")).isEqualTo("CANCELLED");
        assertThat(refresh(asha, id).body().get("refunds")).isEmpty();
        orderPayments.checkGivenUp();
        orderPayments.checkGivenUp();
        Reply order = refresh(asha, id);
        assertThat(order.body().get("refunds")).hasSize(1);
        assertThat(order.number("/refunds/0/amount")).isEqualTo(230);
        refunds.processDue();
        assertThat(refresh(asha, id).text("/paymentStatus")).isEqualTo("REFUNDED");
    }

    @Test
    void cancellingAPaidOrderRefundsIt() {
        Shopper asha = shopperInNewZone();
        String id = order(asha, "CARD", goods(200, 9), 1).text("/id");
        pay(asha, id);
        Reply cancelled = post("/orders/" + id + "/cancel", asha.token(), Map.of("reason", "Changed my mind"));
        assertThat(cancelled.text("/refunds/0/status")).isEqualTo("REQUESTED");
        refunds.processDue();
        Reply done = refresh(asha, id);
        assertThat(done.text("/refunds/0/status")).isEqualTo("COMPLETED");
        assertThat(done.text("/paymentStatus")).isEqualTo("REFUNDED");
    }

    @Test
    void staffRefundPartsButNeverMoreThanWasPaid() {
        Shopper asha = shopperInNewZone();
        String id = order(asha, "UPI", goods(200, 9), 1).text("/id");
        assertThat(refund(id, 10, admin).code()).isEqualTo("NOT_PAID");
        pay(asha, id);
        assertThat(refund(id, 100, signInStaff("PACKING_STAFF").text("/accessToken")).status()).isEqualTo(403);
        assertThat(refund(id, 100, admin).status()).isEqualTo(201);
        assertThat(refund(id, 130.01, admin).code()).isEqualTo("REFUND_TOO_LARGE");
        refunds.processDue();
        assertThat(refresh(asha, id).text("/paymentStatus")).isEqualTo("PARTIALLY_REFUNDED");
        assertThat(refund(id, 130, admin).status()).isEqualTo(201);
        refunds.processDue();
        assertThat(refresh(asha, id).text("/paymentStatus")).isEqualTo("REFUNDED");
        String refund = get("/admin/refunds?status=COMPLETED", admin).text("/items/0/refund/id");
        assertThat(post("/admin/refunds/" + refund + "/paid", admin, Map.of("reference", "UPI 1")).code()).isEqualTo("REFUND_IS_AUTOMATIC");
    }

    private Reply refund(String orderId, Object amount, String token) {
        return post("/admin/orders/" + orderId + "/refunds", token, Map.of("amount", amount, "reason", "Goodwill"));
    }

    @Test
    void theWebhookNeedsNoLoginButNothingElseDoes() {
        assertThat(post("/payments/simulator/" + UUID.randomUUID(), null, Map.of("succeed", true)).status()).isEqualTo(401);
    }
}
