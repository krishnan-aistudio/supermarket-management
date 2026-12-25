package com.supermarket.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

class DeliveryIT extends DeliveryFixture {

    @Test
    void takesACashOrderFromTheCounterToTheDoor() {
        Place kochi = place();
        Rider rahul = riderOnDuty(kochi.zone());
        String order = waitingOrder(kochi.shopper(), "COD");
        dispatch.dispatch();

        Reply offer = get("/delivery/assignments", rahul.token());
        assertThat(offer.body().size()).isEqualTo(1);
        String id = offer.text("/0/id");
        assertThat(offer.text("/0/status")).isEqualTo("OFFERED");
        assertThat(offer.text("/0/orderStatus")).isEqualTo("READY_FOR_DISPATCH");
        assertThat(offer.body().at("/0").hasNonNull("customer")).isFalse();
        assertThat(offer.body().toString()).doesNotContain("Asha", "9876543210", "Marine Drive");
        assertThat(tracking(kochi.shopper(), order).body().hasNonNull("courier")).isFalse();

        Reply accepted = answer(rahul, id, "accept");
        assertThat(accepted.text("/customer/name")).isEqualTo("Asha Nair");
        assertThat(accepted.text("/customer/instructions")).isEqualTo("Ring twice");
        assertThat(accepted.number("/cashToCollect")).isEqualTo(260);
        assertThat(accepted.text("/orderStatus")).isEqualTo("DELIVERY_ASSIGNED");
        assertThat(answer(rahul, id, "accept").status()).as("a retry").isEqualTo(200);
        assertThat(answer(rahul, id, "reject").code()).isEqualTo("ALREADY_ACCEPTED");

        assertThat(step(rahul, id, "OUT_FOR_DELIVERY").code()).isEqualTo("WRONG_ORDER_STATUS");
        assertThat(step(rahul, id, "PICKED_UP").text("/orderStatus")).isEqualTo("PICKED_UP");
        assertThat(tracking(kochi.shopper(), order).body().hasNonNull("deliveryCode")).isFalse();
        assertThat(step(rahul, id, "OUT_FOR_DELIVERY").status()).isEqualTo(200);
        assertThat(step(rahul, id, "OUT_FOR_DELIVERY").status()).as("a retry").isEqualTo(200);

        String code = tracking(kochi.shopper(), order).text("/deliveryCode");
        assertThat(code).matches("\\d{4}");
        assertThat(step(rahul, id, Map.of("status", "DELIVERED", "code", code)).code()).isEqualTo("CASH_NOT_CONFIRMED");
        assertThat(step(rahul, id, Map.of("status", "DELIVERED", "cashCollected", true)).code()).isEqualTo("CODE_REQUIRED");
        assertThat(step(rahul, id, Map.of("status", "DELIVERED", "cashCollected", true, "code", other(code))).code()).isEqualTo("WRONG_CODE");
        assertThat(upload(HttpMethod.POST, "/delivery/assignments/" + id + "/photo", rahul.token(), picture(), null, null).body().get("hasPhoto").asBoolean())
                .isTrue();
        Reply done = step(rahul, id, Map.of("status", "DELIVERED", "cashCollected", true, "code", code));
        assertThat(done.text("/status")).isEqualTo("COMPLETED");
        assertThat(done.body().hasNonNull("customer")).as("contact details after the delivery").isFalse();
        assertThat(step(rahul, id, Map.of("status", "DELIVERED", "cashCollected", true, "code", code)).status()).as("a retry").isEqualTo(200);

        Reply paid = refresh(kochi.shopper(), order);
        assertThat(paid.text("/status")).isEqualTo("DELIVERED");
        assertThat(paid.text("/paymentStatus")).isEqualTo("PAID");
        assertThat(values(paid, "/timeline", "status")).endsWith("READY_FOR_DISPATCH", "DELIVERY_ASSIGNED", "PICKED_UP", "OUT_FOR_DELIVERY", "DELIVERED");
        Reply after = tracking(kochi.shopper(), order);
        assertThat(after.body().hasNonNull("courier")).isFalse();
        assertThat(after.body().hasNonNull("position")).isFalse();

        Reply day = get("/delivery/day", rahul.token());
        assertThat(day.number("/completed")).isEqualTo(1);
        assertThat(day.number("/cashCollected")).isEqualTo(260);
        Reply staffView = get("/admin/delivery/assignments?orderId=" + order, admin);
        assertThat(staffView.body().at("/items/0/codeConfirmed").asBoolean()).isTrue();
        assertThat(staffView.text("/items/0/method")).isEqualTo("AUTOMATIC");
        assertThat(jdbc.queryForList("select body from notifications where data->>'orderId' = ?", String.class, order))
                .anyMatch(text -> text.contains("on its way")).noneMatch(text -> text.contains(code));
    }

    private static String other(String code) {
        return code.equals("0000") ? "1111" : "0000";
    }

    @Test
    void locksTheCodeAfterFiveWrongOnes() {
        Place kochi = place();
        Rider rahul = riderOnDuty(kochi.zone());
        String order = waitingOrder(kochi.shopper(), "UPI");
        String id = onTheRoad(order, rahul);
        String code = tracking(kochi.shopper(), order).text("/deliveryCode");
        for (int i = 0; i < 5; i++) {
            assertThat(step(rahul, id, Map.of("status", "DELIVERED", "code", other(code))).code()).isEqualTo("WRONG_CODE");
        }
        assertThat(step(rahul, id, Map.of("status", "DELIVERED", "code", code)).code()).isEqualTo("CODE_LOCKED");
        assertThat(get("/delivery/assignments", rahul.token()).body().at("/0/codeLocked").asBoolean()).isTrue();
        assertThat(tracking(new Shopper(admin, null), order).body().hasNonNull("deliveryCode")).as("staff do not see the code").isFalse();

        assertThat(deliveryStatus(order, "DELIVERED").status()).isEqualTo(200);
        assertThat(get("/delivery/assignments", rahul.token()).body().size()).isZero();
        assertThat(get("/delivery/day", rahul.token()).number("/completed")).isEqualTo(1);
    }

    /** Two offers cannot exist, so this has one partner answer twice at once while staff give the order to another. */
    @Test
    void twoPartnersNeverHoldTheSameOrder() throws Exception {
        Place kochi = place();
        Rider rahul = riderOnDuty(kochi.zone());
        Rider meera = riderOnDuty(kochi.zone());
        for (int round = 0; round < 5; round++) {
            String order = waitingOrder(shopperAtSameDoor(kochi), "COD");
            String first = assign(order, rahul.id()).text("/id");
            List<Callable<Reply>> rush = new ArrayList<>(List.of(() -> answer(rahul, first, "accept"), () -> answer(rahul, first, "accept"),
                    () -> assign(order, meera.id()), () -> assign(order, meera.id())));
            try (var threads = Executors.newFixedThreadPool(rush.size())) {
                for (var reply : threads.invokeAll(rush)) {
                    assertThat(reply.get().status()).as(reply.get().body().toString()).isIn(200, 201, 409);
                }
            }
            assertThat(jdbc.queryForObject("select count(*) from delivery_assignments where order_id = ?::uuid and status in ('OFFERED', 'ACCEPTED')",
                    Integer.class, order)).isEqualTo(1);
            String holder = jdbc.queryForObject("select partner_id::text from delivery_assignments where order_id = ?::uuid and status in ('OFFERED', 'ACCEPTED')",
                    String.class, order);
            assertThat(holder).isEqualTo(meera.id());
            assertThat(answer(rahul, first, "accept").code()).isEqualTo("OFFER_GONE");
            assertThat(status(order)).isEqualTo("READY_FOR_DISPATCH");
            post("/admin/orders/" + order + "/cancel", admin, Map.of("reason", "Test over"));
        }
        assertThat(get("/delivery/assignments", meera.token()).body().size()).isZero();
    }

    private Shopper shopperAtSameDoor(Place place) {
        return shopperAtDoor(jdbc.queryForObject("select pincode from delivery_zone_pincodes where zone_id = ?::uuid", String.class, place.zone()).trim());
    }

    @Test
    void offersGoToTheNextPartner() {
        Place kochi = place();
        Rider near = riderOnDuty(kochi.zone());
        Rider far = rider(terms(kochi.zone()));
        put("/delivery/duty", far.token(), Map.of("onDuty", true, "position", Map.of("latitude", 9.99, "longitude", 76.26)));
        String order = waitingOrder(kochi.shopper(), "COD");
        assertThat(values(get("/admin/delivery/orders/" + order + "/candidates", admin), "", "partnerId")).startsWith(near.id(), far.id());

        dispatch.dispatch();
        String first = get("/delivery/assignments", near.token()).text("/0/id");
        assertThat(get("/delivery/assignments", far.token()).body().size()).isZero();
        assertThat(answer(far, first, "accept").status()).isEqualTo(404);
        assertThat(answer(near, first, "reject").text("/status")).isEqualTo("REJECTED");
        dispatch.dispatch();
        String second = get("/delivery/assignments", far.token()).text("/0/id");

        jdbc.update("update delivery_assignments set offer_expires_at = now() - interval '1 second' where id = ?::uuid", second);
        assertThat(get("/delivery/assignments", far.token()).body().size()).isZero();
        assertThat(answer(far, second, "accept").code()).isEqualTo("OFFER_GONE");
        dispatch.dispatch();
        assertThat(get("/admin/delivery/assignments?orderId=" + order, admin).body().at("/items").valueStream().map(a -> a.get("status").asString()))
                .containsExactly("EXPIRED", "REJECTED");
        assertThat(assign(order, null).code()).as("both were asked a moment ago").isEqualTo("NO_PARTNER_AVAILABLE");
        assertThat(assign(order, near.id()).status()).as("staff may ask again").isEqualTo(201);
        today(near, "offered", 2, "rejected", 1, "pending", 1);
    }

    private void today(Rider rider, Object... expected) {
        String date = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")).toString();
        Reply numbers = get("/admin/delivery/partners/" + rider.id() + "/performance?from=" + date + "&to=" + date, admin);
        for (int i = 0; i < expected.length; i += 2) {
            assertThat(numbers.body().get((String) expected[i]).asInt()).as((String) expected[i]).isEqualTo(expected[i + 1]);
        }
    }

    @Test
    void respectsWhatAPartnerCanTake() {
        Place kochi = place();
        Rider away = riderOnDuty(place().zone());
        Rider off = rider(terms(kochi.zone()));
        Map<String, Object> weak = terms(kochi.zone());
        weak.put("vehicle", Map.of("type", "BICYCLE", "capacityKg", 0.1));
        Rider cyclist = rider(weak);
        duty(cyclist, true);
        String order = waitingOrder(kochi.shopper(), "COD");
        dispatch.dispatch();
        assertThat(get("/admin/delivery/assignments?orderId=" + order, admin).number("/totalItems")).isZero();
        Map<String, String> obstacles = new HashMap<>();
        get("/admin/delivery/orders/" + order + "/candidates", admin).body()
                .forEach(c -> obstacles.put(c.get("partnerId").asString(), c.get("obstacles").toString()));
        assertThat(obstacles.get(away.id())).contains("OTHER_ZONE");
        assertThat(obstacles.get(off.id())).contains("OFF_DUTY");
        assertThat(obstacles.get(cyclist.id())).contains("TOO_HEAVY");
        assertThat(assign(order, off.id()).code()).isEqualTo("PARTNER_UNAVAILABLE");
        assertThat(assign(order, cyclist.id()).status()).isEqualTo(201);
    }

    @Test
    void anOrderForALaterSlotWaits() {
        Place kochi = place();
        Rider rahul = riderOnDuty(kochi.zone());
        String order = order(kochi.shopper(), "COD", goods(200, 9), 1).text("/id");
        staff(order, "confirm");
        staff(order, "start-picking");
        pack(order);
        staff(order, "ready");
        dispatch.dispatch();
        assertThat(get("/delivery/assignments", rahul.token()).body().size()).isZero();
        assertThat(assign(order, rahul.id()).status()).isEqualTo(201);
    }

    @Test
    void staffGiveAnOrderToSomeoneElseOnTheRoad() {
        Place kochi = place();
        Rider rahul = riderOnDuty(kochi.zone());
        Rider meera = riderOnDuty(kochi.zone());
        String order = waitingOrder(kochi.shopper(), "UPI");
        String first = onTheRoad(order, rahul);
        String oldCode = tracking(kochi.shopper(), order).text("/deliveryCode");
        assertThat(assign(order, rahul.id()).code()).isEqualTo("ALREADY_ASSIGNED");
        Reply given = assign(order, meera.id());
        assertThat(given.text("/method")).isEqualTo("REASSIGNMENT");
        assertThat(status(order)).isEqualTo("READY_FOR_DISPATCH");
        assertThat(step(rahul, first, Map.of("status", "DELIVERED", "code", oldCode)).code()).isEqualTo("ASSIGNMENT_ENDED");
        assertThat(get("/delivery/assignments", rahul.token()).body().size()).isZero();

        answer(meera, given.text("/id"), "accept");
        step(meera, given.text("/id"), "PICKED_UP");
        step(meera, given.text("/id"), "OUT_FOR_DELIVERY");
        assertThat(step(meera, given.text("/id"), "DELIVERY_FAILED").code()).isEqualTo("REASON_REQUIRED");
        assertThat(step(meera, given.text("/id"), Map.of("status", "DELIVERY_FAILED", "reason", "Nobody home")).text("/status")).isEqualTo("FAILED");
        assertThat(status(order)).isEqualTo("DELIVERY_FAILED");
        assertThat(assign(order, rahul.id()).status()).as("a second try").isEqualTo(201);
        assertThat(jdbc.queryForObject("select count(*) from invoices where order_id = ?::uuid", Integer.class, order)).isEqualTo(1);
    }

    @Test
    void oneDeliveryAtATimeAndNoGoingHomeWithTheGoods() {
        Place kochi = place();
        Rider rahul = riderOnDuty(kochi.zone());
        String first = waitingOrder(kochi.shopper(), "UPI");
        Shopper ravi = shopperAtSameDoor(kochi);
        String second = waitingOrder(ravi, "UPI");
        onTheRoad(first, rahul);
        String next = assign(second, rahul.id()).text("/id");
        answer(rahul, next, "accept");
        assertThat(step(rahul, next, "PICKED_UP").status()).isEqualTo(200);
        assertThat(step(rahul, next, "OUT_FOR_DELIVERY").code()).isEqualTo("FINISH_CURRENT_DELIVERY");
        position(rahul, 9.9301);
        Reply waiting = tracking(ravi, second);
        assertThat(waiting.body().get("finishingAnotherDelivery").asBoolean()).isTrue();
        assertThat(waiting.body().hasNonNull("position")).as("another customer's door").isFalse();
        assertThat(waiting.body().hasNonNull("estimatedArrivalAt")).isTrue();

        assertThat(duty(rahul, false).code()).isEqualTo("GOODS_ON_BOARD");
        assertThat(post("/admin/delivery/partners/" + rahul.id() + "/deactivate", admin, null).code()).isEqualTo("GOODS_ON_BOARD");
    }

    @Test
    void goingOffDutyGivesOrdersBack() {
        Place kochi = place();
        Rider rahul = riderOnDuty(kochi.zone());
        String order = waitingOrder(kochi.shopper(), "UPI");
        String id = assign(order, rahul.id()).text("/id");
        answer(rahul, id, "accept");
        assertThat(tracking(kochi.shopper(), order).body().hasNonNull("position")).isTrue();
        assertThat(duty(rahul, false).body().get("onDuty").asBoolean()).isFalse();
        assertThat(status(order)).isEqualTo("READY_FOR_DISPATCH");
        assertThat(position(rahul, 9.931).code()).isEqualTo("OFF_DUTY");
        assertThat(jdbc.queryForMap("select last_latitude, last_location_at from delivery_partners where id = ?::uuid", rahul.id()).values())
                .containsOnlyNulls();
    }

    @Test
    void recordsAPositionOnlyWhileSomethingIsDelivered() {
        Place kochi = place();
        Rider rahul = riderOnDuty(kochi.zone());
        assertThat(position(rahul, 9.9301).body().get("keepTracking").asBoolean()).isFalse();
        String order = waitingOrder(kochi.shopper(), "UPI");
        String id = onTheRoad(order, rahul);
        assertThat(position(rahul, 9.9320).body().get("keepTracking").asBoolean()).isTrue();
        Reply seen = tracking(kochi.shopper(), order);
        assertThat(seen.number("/position/latitude")).isEqualTo(9.932);
        assertThat(seen.number("/distanceKm")).isBetween(0.9, 1.2);
        assertThat(seen.text("/courier/name")).isEqualTo("Rahul Das");
        assertThat(seen.text("/courier/phone")).isEqualTo(rahul.phone());
        assertThat(status(order)).isEqualTo("OUT_FOR_DELIVERY");

        position(rahul, 9.9360);
        assertThat(status(order)).as("within half a kilometre").isEqualTo("ARRIVING_SOON");
        // Measured before the last one, or too rough to use.
        post("/delivery/location", rahul.token(), Map.of("latitude", 9.9, "longitude", 76.26, "recordedAt", "2026-01-01T00:00:00Z"));
        post("/delivery/location", rahul.token(), Map.of("latitude", 9.9, "longitude", 76.26, "accuracyMetres", 3000));
        assertThat(tracking(kochi.shopper(), order).number("/position/latitude")).isEqualTo(9.936);
        assertThat(post("/delivery/location", rahul.token(), Map.of("latitude", 99, "longitude", 76.26)).status()).isEqualTo(400);

        step(rahul, id, Map.of("status", "DELIVERED", "code", tracking(kochi.shopper(), order).text("/deliveryCode")));
        assertThat(position(rahul, 9.9400).body().get("keepTracking").asBoolean()).isFalse();
        Reply route = get("/admin/delivery/assignments/" + id + "/route", admin);
        assertThat(route.body().valueStream().map(p -> p.get("latitude").asDouble())).containsExactly(9.932, 9.936);

        jdbc.update("update delivery_location_history set received_at = now() - interval '31 days' where assignment_id = ?::uuid", id);
        dispatch.deleteOldRoutes();
        assertThat(get("/admin/delivery/assignments/" + id + "/route", admin).body().size()).isZero();
    }

    @Test
    void nobodyFollowsSomebodyElse() {
        Place kochi = place();
        Rider rahul = riderOnDuty(kochi.zone());
        Rider meera = riderOnDuty(kochi.zone());
        String order = waitingOrder(kochi.shopper(), "UPI");
        String id = onTheRoad(order, rahul);
        assertThat(get("/delivery/" + order + "/tracking", customerToken()).status()).isEqualTo(404);
        assertThat(get("/delivery/" + order + "/tracking", null).status()).isEqualTo(401);
        assertThat(get("/delivery/" + order + "/tracking", meera.token()).status()).isEqualTo(403);
        assertThat(step(meera, id, "ARRIVING_SOON").status()).isEqualTo(404);
        assertThat(get("/delivery/assignments", kochi.shopper().token()).status()).isEqualTo(403);
        assertThat(get("/admin/delivery/partners", rahul.token()).status()).isEqualTo(403);
        assertThat(get("/delivery/me", admin).code()).isEqualTo("NOT_A_PARTNER");
    }

    @Test
    void earningsFollowTheStoresSettings() {
        assertThat(get("/admin/delivery/settings", admin).body().get("automatic").asBoolean()).isTrue();
        Place kochi = place();
        Rider rahul = riderOnDuty(kochi.zone());
        try {
            assertThat(put("/admin/delivery/settings", admin, Map.of("automatic", false, "offerSeconds", 45, "baseEarning", 20, "earningPerKm", 10)).status())
                    .isEqualTo(200);
            String order = waitingOrder(kochi.shopper(), "UPI");
            dispatch.dispatch();
            assertThat(get("/delivery/assignments", rahul.token()).body().size()).as("automatic is off").isZero();
            String id = onTheRoad(order, rahul);
            // 1.0 km as the crow flies, 1.3 by road.
            assertThat(get("/delivery/assignments", rahul.token()).number("/0/earning")).isEqualTo(33.0);
            step(rahul, id, Map.of("status", "DELIVERED", "code", tracking(kochi.shopper(), order).text("/deliveryCode")));
            assertThat(get("/delivery/day", rahul.token()).number("/earnings")).isEqualTo(33.0);
            assertThat(get("/delivery/me", rahul.token()).body().get("showsEarnings").asBoolean()).isTrue();
        } finally {
            put("/admin/delivery/settings", admin, Map.of("automatic", true, "offerSeconds", 60));
        }
    }
}
