package com.supermarket.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class CheckoutIT extends OrderFixture {

    @Test
    void placesACashOrder() {
        Shopper asha = shopperInNewZone();
        String rice = goods(80, 10);
        Reply order = order(asha, "COD", rice, 3);
        assertThat(order.text("/orderNumber")).matches("ORD-\\d{6}");
        assertThat(order.text("/status")).isEqualTo("ORDER_PLACED");
        assertThat(order.text("/paymentStatus")).isEqualTo("PENDING");
        assertThat(order.body().hasNonNull("payBefore")).isFalse();
        assertThat(order.number("/total")).isEqualTo(270);
        assertThat(order.number("/deliveryFee")).isEqualTo(30);
        assertThat(order.text("/address/line1")).isEqualTo("12 Marine Drive");
        assertThat(order.text("/delivery/startsAt")).startsWith("09:00");
        assertThat(order.body().get("canCancel").asBoolean()).isTrue();
        assertThat(order.body().get("timeline")).hasSize(1);

        assertThat(reserved(rice)).isEqualTo(3);
        assertThat(onHand(rice)).isEqualTo(10);
        assertThat(get("/cart", asha.token()).body().get("items")).isEmpty();

        Reply mine = get("/orders/my-orders", asha.token());
        assertThat(values(mine, "/items", "id")).containsExactly(order.text("/id"));
        assertThat(mine.body().at("/items/0/preview")).hasSize(1);
        assertThat(mine.body().at("/items/0/awaitingPayment").asBoolean()).isFalse();
    }

    @Test
    void keepsOrdersPrivate() {
        Shopper asha = shopperInNewZone();
        String id = order(asha, "COD", goods(200, 5), 1).text("/id");
        String other = customerToken();
        assertThat(get("/orders/" + id, other).status()).isEqualTo(404);
        assertThat(post("/orders/" + id + "/cancel", other, Map.of("reason", "x")).status()).isEqualTo(404);
        assertThat(post("/orders/" + id + "/payment", other, null).status()).isEqualTo(404);
        assertThat(post("/orders/" + id + "/reorder", other, null).status()).isEqualTo(404);
        assertThat(get("/orders/" + id + "/invoice", other).status()).isEqualTo(404);
        assertThat(get("/orders/my-orders", other).body().get("items")).isEmpty();
        assertThat(get("/admin/orders/" + id, other).status()).isEqualTo(403);
    }

    @Test
    void theSameKeyNeverOrdersTwice() throws Exception {
        Shopper asha = shopperInNewZone();
        String rice = goods(200, 10);
        addToCart(asha, rice, 1);
        Map<String, Object> request = orderRequest(asha, "COD");
        String key = UUID.randomUUID().toString();
        List<Reply> replies = together(4, () -> place(asha, key, request));
        assertThat(replies).allMatch(reply -> reply.status() == 201);
        assertThat(replies.stream().map(reply -> reply.text("/id")).distinct()).hasSize(1);
        assertThat(reserved(rice)).isEqualTo(1);

        // A new key orders again, so an empty cart is a problem then.
        assertThat(place(asha, UUID.randomUUID().toString(), request).code()).isEqualTo("CART_EMPTY");
    }

    @Test
    void needsAKey() {
        Shopper asha = shopperInNewZone();
        addToCart(asha, goods(200, 1), 1);
        assertThat(post("/orders", asha.token(), orderRequest(asha, "COD")).status()).isEqualTo(400);
        assertThat(place(asha, "short", orderRequest(asha, "COD")).status()).isEqualTo(400);
    }

    @Test
    void neverSellsTheSameThingTwice() throws Exception {
        String pincode = newPincode();
        zone(pincode, 50);
        String last = goods(200, 3);
        List<Callable<Reply>> tries = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            Shopper shopper = shopper(pincode);
            addToCart(shopper, last, 1);
            Map<String, Object> request = orderRequest(shopper, "COD");
            tries.add(() -> place(shopper, UUID.randomUUID().toString(), request));
        }
        List<Reply> replies = together(tries);
        assertThat(replies.stream().filter(reply -> reply.status() == 201)).hasSize(3);
        assertThat(replies.stream().filter(reply -> reply.status() != 201)).allMatch(reply -> reply.status() == 409);
        assertThat(reserved(last)).isEqualTo(3);
    }

    @Test
    void neverOverbooksASlot() throws Exception {
        String pincode = newPincode();
        zone(pincode, 2);
        String rice = goods(200, 50);
        List<Callable<Reply>> tries = new ArrayList<>();
        Shopper first = null;
        for (int i = 0; i < 5; i++) {
            Shopper shopper = shopper(pincode);
            first = shopper;
            addToCart(shopper, rice, 1);
            Map<String, Object> request = orderRequest(shopper, "COD");
            tries.add(() -> place(shopper, UUID.randomUUID().toString(), request));
        }
        List<Reply> replies = together(tries);
        assertThat(replies.stream().filter(reply -> reply.status() == 201)).hasSize(2);
        assertThat(replies.stream().filter(reply -> reply.status() != 201)).allMatch(reply -> reply.code().equals("SLOT_FULL"));
        // Nothing else of the refused orders is left.
        assertThat(reserved(rice)).isEqualTo(2);
        Reply options = get("/checkout/options?addressId=" + first.addressId(), first.token());
        assertThat(options.body().get("slots").valueStream().filter(day -> day.at("/slots/0/full").asBoolean())).hasSize(1);
    }

    @Test
    void askAgainWhenThePriceChanged() {
        Shopper asha = shopperInNewZone();
        var made = onSale(product("Changing " + tag(), "snacks"), 80);
        stockIn(made.variant(), 9);
        addToCart(asha, made.variant(), 2);
        Map<String, Object> request = orderRequest(asha, "COD");
        jdbc.update("update product_variants set selling_price = 90 where id = ?::uuid", made.variant());
        Reply refused = place(asha, UUID.randomUUID().toString(), request);
        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.code()).isEqualTo("TOTAL_CHANGED");
        assertThat(reserved(made.variant())).isZero();
        assertThat(place(asha, "COD").number("/total")).isEqualTo(210);
    }

    @Test
    void refusesWhatCannotBeDelivered() {
        Shopper asha = shopperInNewZone();
        String rice = goods(80, 9);
        addToCart(asha, rice, 1);
        assertThat(place(asha, "COD").code()).isEqualTo("BELOW_MINIMUM_ORDER");

        addToCart(asha, rice, 2);
        Map<String, Object> request = orderRequest(asha, "COD");
        request.put("deliveryDate", "2020-01-01");
        assertThat(place(asha, UUID.randomUUID().toString(), request).code()).isEqualTo("SLOT_CLOSED");
        request.remove("slotId");
        assertThat(place(asha, UUID.randomUUID().toString(), request).status()).isEqualTo(400);

        String far = post("/customers/me/addresses", asha.token(), addressIn(newPincode(), "Kerala")).text("/id");
        request = orderRequest(asha, "COD");
        request.put("addressId", far);
        assertThat(place(asha, UUID.randomUUID().toString(), request).code()).isEqualTo("NOT_DELIVERABLE");
    }

    @Test
    void deliversExpressWithoutASlot() {
        Shopper asha = shopperInNewZone();
        addToCart(asha, goods(600, 9), 1);
        Reply order = place(asha, UUID.randomUUID().toString(),
                Map.of("addressId", asha.addressId(), "deliveryType", "EXPRESS", "paymentMethod", "COD", "expectedTotal", 660));
        assertThat(order.status()).isEqualTo(201);
        assertThat(order.text("/delivery/type")).isEqualTo("EXPRESS");
        assertThat(order.body().at("/delivery").hasNonNull("date")).isFalse();
    }

    @Test
    void countsCouponUseAndGivesItBackOnCancel() {
        Shopper asha = shopperInNewZone();
        String rice = goods(200, 9);
        String code = coupon(Map.of("discountType", "FLAT", "discountValue", 50, "usageLimit", 1));
        addToCart(asha, rice, 1);
        useCoupon(asha, code);
        Reply order = place(asha, "COD");
        assertThat(order.number("/total")).isEqualTo(180);
        assertThat(order.text("/couponCode")).isEqualTo(code);
        assertThat(order.number("/items/0/lineTotal")).isEqualTo(150);

        Shopper ravi = shopperInNewZone();
        addToCart(ravi, rice, 1);
        assertThat(useCoupon(ravi, code).code()).isEqualTo("COUPON_NOT_USABLE");
        post("/orders/" + order.text("/id") + "/cancel", asha.token(), Map.of("reason", "Changed my mind"));
        assertThat(useCoupon(ravi, code).number("/discount")).isEqualTo(50);
    }

    @Test
    void cancellingFreesEverything() {
        Shopper asha = shopperInNewZone();
        String rice = goods(200, 9);
        String id = order(asha, "COD", rice, 2).text("/id");
        Reply cancelled = post("/orders/" + id + "/cancel", asha.token(), Map.of("reason", "Changed my mind"));
        assertThat(cancelled.text("/status")).isEqualTo("CANCELLED");
        assertThat(cancelled.text("/cancellationReason")).isEqualTo("Changed my mind");
        assertThat(cancelled.body().get("canCancel").asBoolean()).isFalse();
        assertThat(reserved(rice)).isZero();
        assertThat(jdbc.queryForObject("select sum(booked_orders) from delivery_slot_bookings b join customer_orders o on o.delivery_slot_id = b.slot_id "
                + "where o.id = ?::uuid", Integer.class, id)).isZero();
        assertThat(post("/orders/" + id + "/cancel", asha.token(), Map.of("reason", "Again")).code()).isEqualTo("TOO_LATE_TO_CANCEL");
    }

    @Test
    void customersCannotCancelOncePickingStarts() {
        Shopper asha = shopperInNewZone();
        String id = order(asha, "COD", goods(200, 9), 2).text("/id");
        staff(id, "confirm");
        staff(id, "start-picking");
        assertThat(post("/orders/" + id + "/cancel", asha.token(), Map.of("reason", "Late")).code()).isEqualTo("TOO_LATE_TO_CANCEL");
    }

    @Test
    void ordersAgain() {
        Shopper asha = shopperInNewZone();
        String plenty = goods(200, 20);
        String few = goods(100, 3);
        String gone = goods(50, 1);
        addToCart(asha, plenty, 2);
        addToCart(asha, few, 2);
        addToCart(asha, gone, 1);
        String id = place(asha, "COD").text("/id");
        Reply again = post("/orders/" + id + "/reorder", asha.token(), null);
        assertThat(again.body().get("unavailable")).hasSize(1);
        Reply cart = get("/cart", asha.token());
        assertThat(cart.body().get("items")).hasSize(2);
        assertThat(cart.number("/itemsTotal")).isEqualTo(500);
    }

    private static List<Reply> together(int times, Callable<Reply> work) throws Exception {
        return together(Collections.nCopies(times, work));
    }

    private static List<Reply> together(List<Callable<Reply>> work) throws Exception {
        try (var pool = Executors.newFixedThreadPool(work.size())) {
            List<Reply> replies = new ArrayList<>();
            for (Future<Reply> future : pool.invokeAll(work)) {
                replies.add(future.get());
            }
            return replies;
        }
    }
}
