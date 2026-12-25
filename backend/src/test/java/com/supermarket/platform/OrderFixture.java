package com.supermarket.platform;

import static org.assertj.core.api.Assertions.assertThat;

import com.supermarket.platform.order.application.OrderPaymentService;
import com.supermarket.platform.payment.application.RefundService;
import com.supermarket.platform.payment.gateway.SimulatedGateway;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;

/**
 * Shops through the real API. Each test delivers to its own PIN code. Unless a test says otherwise, delivery costs 30, is free
 * from 500, and needs an order of 100.
 */
abstract class OrderFixture extends CatalogueFixture {

    private static final AtomicInteger NEXT_PINCODE = new AtomicInteger(ThreadLocalRandom.current().nextInt(100_000, 800_000));

    @Autowired
    protected OrderPaymentService orderPayments;
    @Autowired
    protected RefundService refunds;
    @Autowired
    protected SimulatedGateway simulator;

    protected record Shopper(String token, String addressId) {
    }

    protected record Slot(String id, String date) {
    }

    protected static String newPincode() {
        return String.valueOf(NEXT_PINCODE.getAndIncrement());
    }

    protected static Map<String, Object> zoneRequest(String... pincodes) {
        return new HashMap<>(Map.of("name", "Zone " + tag(), "pincodes", List.of(pincodes), "minOrderValue", 100, "standardFee", 30,
                "freeDeliveryThreshold", 500, "expressEnabled", true, "expressFee", 60, "active", true));
    }

    /** Delivers to this PIN code, with a slot every day that takes this many orders. */
    protected String zone(String pincode, int ordersPerSlot) {
        Reply zone = post("/admin/delivery/zones", admin, zoneRequest(pincode));
        assertThat(zone.status()).isEqualTo(201);
        assertThat(post("/admin/delivery/zones/" + zone.text("/id") + "/slots", admin, Map.of("days",
                List.of("MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"), "startsAt", "09:00",
                "endsAt", "11:00", "cutoffMinutes", 60, "maxOrders", ordersPerSlot)).status()).isEqualTo(201);
        return zone.text("/id");
    }

    protected static Map<String, Object> addressIn(String pincode, String state) {
        return new HashMap<>(Map.of("label", "Home", "recipientName", "Asha Nair", "recipientPhone", "9876543210", "line1", "12 Marine Drive",
                "city", "Kochi", "state", state, "pincode", pincode, "makeDefault", true));
    }

    protected Shopper shopper(String pincode) {
        String token = customerToken();
        return new Shopper(token, post("/customers/me/addresses", token, addressIn(pincode, "Kerala")).text("/id"));
    }

    protected Shopper shopperInNewZone() {
        String pincode = newPincode();
        zone(pincode, 50);
        return shopper(pincode);
    }

    /** A size of a new product with this price and this many in stock. */
    protected String goods(double price, Object stock) {
        String variant = onSale(product("Goods " + tag(), "snacks"), price).variant();
        assertThat(stockIn(variant, stock).status()).isEqualTo(200);
        return variant;
    }

    protected Reply addToCart(Shopper shopper, String variant, Object quantity) {
        return put("/cart/items/" + variant, shopper.token(), Map.of("quantity", quantity));
    }

    /** The slot of the day after tomorrow, which is never past its closing time. */
    protected Slot slot(Shopper shopper) {
        Reply options = get("/checkout/options?addressId=" + shopper.addressId(), shopper.token());
        var day = options.body().at("/slots/" + (options.body().get("slots").size() - 2));
        return new Slot(day.at("/slots/0/id").asString(), day.get("date").asString());
    }

    protected Map<String, Object> orderRequest(Shopper shopper, String method) {
        Slot slot = slot(shopper);
        BigDecimal total = get("/cart?addressId=" + shopper.addressId(), shopper.token()).body().get("total").decimalValue();
        return new HashMap<>(Map.of("addressId", shopper.addressId(), "deliveryType", "STANDARD", "slotId", slot.id(),
                "deliveryDate", slot.date(), "paymentMethod", method, "expectedTotal", total));
    }

    protected Reply place(Shopper shopper, String key, Map<String, Object> request) {
        return callFrom("10.0.0.1", HttpMethod.POST, "/orders", shopper.token(), request, Map.of("Idempotency-Key", key));
    }

    protected Reply place(Shopper shopper, String method) {
        return place(shopper, UUID.randomUUID().toString(), orderRequest(shopper, method));
    }

    /** Orders this many of one size, and expects it to work. */
    protected Reply order(Shopper shopper, String method, String variant, Object quantity) {
        assertThat(addToCart(shopper, variant, quantity).status()).isEqualTo(200);
        Reply placed = place(shopper, method);
        assertThat(placed.status()).as(placed.body().toString()).isEqualTo(201);
        return placed;
    }

    /** Opens the payment, pays, and hands in the proof. */
    protected Reply pay(Shopper shopper, String orderId) {
        Reply receipt = payAtGateway(shopper, orderId);
        return post("/orders/" + orderId + "/payment/confirm", shopper.token(),
                Map.of("paymentId", receipt.text("/paymentId"), "signature", receipt.text("/signature")));
    }

    /** Pays, but the app never tells us. */
    protected Reply payAtGateway(Shopper shopper, String orderId) {
        Reply session = post("/orders/" + orderId + "/payment", shopper.token(), null);
        assertThat(session.status()).isEqualTo(200);
        return post("/payments/simulator/" + session.text("/providerOrderId"), shopper.token(), Map.of("succeed", true));
    }

    protected Reply staff(String orderId, String step) {
        return post("/admin/orders/" + orderId + "/" + step, admin, null);
    }

    protected Reply deliveryStatus(String orderId, String status) {
        return post("/admin/orders/" + orderId + "/delivery-status", admin, Map.of("status", status));
    }

    /** @param shortItems item id and how many there were, in turns */
    protected Reply pack(String orderId, Object... shortItems) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (int i = 0; i < shortItems.length; i += 2) {
            items.add(Map.of("itemId", shortItems[i], "quantity", shortItems[i + 1]));
        }
        return post("/admin/orders/" + orderId + "/pack", admin, Map.of("shortItems", items));
    }

    /** Takes a confirmed or fresh order all the way to the customer's door. */
    protected void deliver(String orderId) {
        for (String step : List.of("confirm", "start-picking")) {
            assertThat(staff(orderId, step).status()).isEqualTo(200);
        }
        assertThat(pack(orderId).status()).isEqualTo(200);
        assertThat(staff(orderId, "ready").status()).isEqualTo(200);
        assertThat(deliveryStatus(orderId, "OUT_FOR_DELIVERY").status()).isEqualTo(200);
        assertThat(deliveryStatus(orderId, "DELIVERED").status()).isEqualTo(200);
    }

    protected double onHand(String variant) {
        return jdbc.queryForObject("select on_hand_quantity from inventory where variant_id = ?::uuid", Double.class, variant);
    }

    protected double reserved(String variant) {
        return jdbc.queryForObject("select reserved_quantity from inventory where variant_id = ?::uuid", Double.class, variant);
    }

    protected Reply refresh(Shopper shopper, String orderId) {
        return get("/orders/" + orderId, shopper.token());
    }

    protected String coupon(Map<String, Object> details) {
        Map<String, Object> coupon = new HashMap<>(Map.of("minPurchaseValue", 0, "perCustomerLimit", 1, "active", true,
                "startsAt", Instant.now().minus(1, ChronoUnit.DAYS).toString(), "endsAt", Instant.now().plus(1, ChronoUnit.DAYS).toString()));
        coupon.putAll(details);
        String code = "C" + tag().toUpperCase();
        Reply made = post("/admin/coupons", admin, Map.of("code", code, "coupon", coupon));
        assertThat(made.status()).as(made.body().toString()).isEqualTo(201);
        return code;
    }

    protected Reply useCoupon(Shopper shopper, String code) {
        return post("/cart/coupon", shopper.token(), Map.of("code", code));
    }
}
