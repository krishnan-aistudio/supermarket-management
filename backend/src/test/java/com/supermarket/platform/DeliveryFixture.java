package com.supermarket.platform;

import static org.assertj.core.api.Assertions.assertThat;

import com.supermarket.platform.dispatch.application.DispatchJob;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import org.springframework.beans.factory.annotation.Autowired;

/** Delivers through the real API. Each partner works in the zone of their test only, so that tests do not get each other's orders. */
abstract class DeliveryFixture extends OrderFixture {

    private static final AtomicInteger NEXT_PLATE = new AtomicInteger(ThreadLocalRandom.current().nextInt(1000, 5_000_000));

    @Autowired
    protected DispatchJob dispatch;

    protected record Rider(String id, String token, String phone) {
    }

    /** The customer's door is about one kilometre from the store as the crow flies. */
    protected record Place(String zone, Shopper shopper) {
    }

    protected Place place() {
        String pincode = newPincode();
        String zone = zone(pincode, 50);
        return new Place(zone, shopperAtDoor(pincode));
    }

    protected Shopper shopperAtDoor(String pincode) {
        String token = customerToken();
        Map<String, Object> address = addressIn(pincode, "Kerala");
        address.putAll(Map.of("latitude", 9.939, "longitude", 76.26, "deliveryInstructions", "Ring twice"));
        return new Shopper(token, post("/customers/me/addresses", token, address).text("/id"));
    }

    protected static Map<String, Object> terms(String zone) {
        return new HashMap<>(Map.of("licenceNumber", "KL" + tag(), "licenceExpiresOn", "2099-12-31", "maxActiveDeliveries", 2,
                "zoneIds", List.of(zone), "vehicle", Map.of("type", "SCOOTER", "registrationNumber", plate(), "capacityKg", 20)));
    }

    protected static String plate() {
        return "KL" + NEXT_PLATE.getAndIncrement();
    }

    protected Rider rider(Map<String, Object> terms) {
        String phone = newPhone();
        Reply made = post("/admin/delivery/partners", admin, Map.of("phone", phone, "fullName", "Rahul Das", "terms", terms));
        assertThat(made.status()).as(made.body().toString()).isEqualTo(201);
        Reply signedIn = signInWithOtp(phone);
        return new Rider(made.text("/id"), signedIn.text("/accessToken"), phone);
    }

    protected Rider riderOnDuty(String zone) {
        Rider rider = rider(terms(zone));
        assertThat(duty(rider, true).status()).isEqualTo(200);
        return rider;
    }

    /** Starts at the store. */
    protected Reply duty(Rider rider, boolean on) {
        return put("/delivery/duty", rider.token(), Map.of("onDuty", on, "position", Map.of("latitude", 9.93, "longitude", 76.26)));
    }

    /** An express order that is packed and waits at the store. */
    protected String waitingOrder(Shopper shopper, String method) {
        assertThat(addToCart(shopper, goods(200, 9), 1).status()).isEqualTo(200);
        Map<String, Object> request = new HashMap<>(orderRequest(shopper, method));
        request.remove("slotId");
        request.remove("deliveryDate");
        request.put("deliveryType", "EXPRESS");
        request.put("expectedTotal", 260);
        Reply placed = place(shopper, UUID.randomUUID().toString(), request);
        assertThat(placed.status()).as(placed.body().toString()).isEqualTo(201);
        String id = placed.text("/id");
        if (!method.equals("COD")) {
            pay(shopper, id);
        }
        for (String step : List.of("confirm", "start-picking")) {
            staff(id, step);
        }
        pack(id);
        assertThat(staff(id, "ready").status()).isEqualTo(200);
        return id;
    }

    protected Reply assign(String orderId, String partnerId) {
        Map<String, Object> request = new HashMap<>(Map.of("orderId", orderId));
        if (partnerId != null) {
            request.put("partnerId", partnerId);
        }
        return post("/admin/delivery/assign", admin, request);
    }

    protected Reply answer(Rider rider, String assignment, String answer) {
        return post("/delivery/assignments/" + assignment + "/" + answer, rider.token(), answer.equals("reject") ? Map.of() : null);
    }

    protected Reply step(Rider rider, String assignment, String status) {
        return step(rider, assignment, Map.of("status", status));
    }

    protected Reply step(Rider rider, String assignment, Map<String, Object> report) {
        return post("/delivery/assignments/" + assignment + "/status", rider.token(), report);
    }

    protected Reply position(Rider rider, double latitude) {
        return post("/delivery/location", rider.token(), Map.of("latitude", latitude, "longitude", 76.26, "accuracyMetres", 8));
    }

    /** Assigns an order by hand and lets the partner take it as far as the road. */
    protected String onTheRoad(String orderId, Rider rider) {
        String assignment = assign(orderId, rider.id()).text("/id");
        assertThat(answer(rider, assignment, "accept").status()).isEqualTo(200);
        assertThat(step(rider, assignment, "PICKED_UP").status()).isEqualTo(200);
        assertThat(step(rider, assignment, "OUT_FOR_DELIVERY").status()).isEqualTo(200);
        return assignment;
    }

    protected Reply tracking(Shopper shopper, String orderId) {
        return get("/delivery/" + orderId + "/tracking", shopper.token());
    }

    protected String status(String orderId) {
        return get("/admin/orders/" + orderId, admin).text("/order/status");
    }

    protected static byte[] picture() {
        try {
            var bytes = new ByteArrayOutputStream();
            ImageIO.write(new BufferedImage(300, 200, BufferedImage.TYPE_INT_RGB), "jpg", bytes);
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
