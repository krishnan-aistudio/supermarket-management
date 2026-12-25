package com.supermarket.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CartIT extends OrderFixture {

    @Test
    void addsChangesAndRemovesProducts() {
        Shopper asha = shopperInNewZone();
        String rice = goods(80, 10);
        String tea = goods(45.50, 10);
        addToCart(asha, rice, 1);
        addToCart(asha, tea, 3);
        Reply cart = addToCart(asha, rice, 2);
        assertThat(cart.body().get("items")).hasSize(2);
        assertThat(cart.number("/itemsTotal")).isEqualTo(296.50);
        assertThat(cart.number("/mrpTotal")).isEqualTo(500);
        // 5% GST is inside the prices.
        assertThat(cart.number("/taxTotal")).isEqualTo(14.12);
        assertThat(cart.text("/items/0/variantId")).isEqualTo(rice);

        assertThat(addToCart(asha, rice, 0).body().get("items")).hasSize(1);
        assertThat(delete("/cart", asha.token()).body().get("items")).isEmpty();
    }

    @Test
    void needsAnAccount() {
        assertThat(get("/cart", null).status()).isEqualTo(401);
        assertThat(get("/cart", admin).status()).isEqualTo(403);
    }

    @Test
    void takesOnlyWhatIsThereAndAllowed() {
        Shopper asha = shopperInNewZone();
        String few = goods(80, 3);
        assertThat(addToCart(asha, few, 4).code()).isEqualTo("INSUFFICIENT_STOCK");
        assertThat(addToCart(asha, few, 1.5).code()).isEqualTo("WHOLE_NUMBER_REQUIRED");
        assertThat(addToCart(asha, "00000000-0000-0000-0000-000000000001", 1).status()).isEqualTo(404);

        Map<String, Object> size = size("Pack", "SKU-" + tag(), 100, 80);
        size.put("maxPerOrder", 2);
        Reply limited = post("/admin/products", admin, Map.of("product", product("Limited " + tag(), "snacks"), "variants", List.of(size)));
        String variant = limited.text("/variants/0/id");
        assertThat(addToCart(asha, variant, 1).code()).isEqualTo("NOT_ON_SALE");
        put("/admin/products/" + limited.text("/id") + "/status", admin, Map.of("status", "ACTIVE"));
        assertThat(addToCart(asha, variant, 1).code()).isEqualTo("INSUFFICIENT_STOCK");
        stockIn(variant, 9);
        assertThat(addToCart(asha, variant, 3).code()).isEqualTo("ORDER_LIMIT");
        assertThat(addToCart(asha, variant, 2).status()).isEqualTo(200);
    }

    @Test
    void showsWhatChangedSinceAndLeavesItOutOfTheTotal() {
        Shopper asha = shopperInNewZone();
        String good = goods(80, 5);
        String gone = goods(100, 5);
        addToCart(asha, good, 1);
        addToCart(asha, gone, 5);
        jdbc.update("update inventory set on_hand_quantity = 3 where variant_id = ?::uuid", gone);
        Reply cart = get("/cart", asha.token());
        assertThat(cart.text("/items/1/problem")).isEqualTo("NOT_ENOUGH_STOCK");
        assertThat(cart.number("/items/1/availableStock")).isEqualTo(3);
        assertThat(cart.number("/total")).isEqualTo(80);
        assertThat(cart.body().get("canCheckout").asBoolean()).isFalse();
    }

    @Test
    void chargesForDeliveryByAddress() {
        Shopper asha = shopperInNewZone();
        String rice = goods(80, 20);
        addToCart(asha, rice, 1);
        Reply small = get("/cart?addressId=" + asha.addressId(), asha.token());
        assertThat(small.number("/delivery/shortOfMinimum")).isEqualTo(20);
        assertThat(small.body().get("canCheckout").asBoolean()).isFalse();

        addToCart(asha, rice, 2);
        Reply enough = get("/cart?addressId=" + asha.addressId(), asha.token());
        assertThat(enough.number("/total")).isEqualTo(190);
        assertThat(enough.number("/delivery/shortOfFree")).isEqualTo(340);
        assertThat(enough.body().get("taxes")).hasSize(2);

        addToCart(asha, rice, 7);
        assertThat(get("/cart?addressId=" + asha.addressId(), asha.token()).number("/total")).isEqualTo(560);
        assertThat(get("/cart?deliveryType=EXPRESS&addressId=" + asha.addressId(), asha.token()).number("/total")).isEqualTo(620);

        Shopper other = shopperInNewZone();
        assertThat(get("/cart?addressId=" + other.addressId(), asha.token()).status()).isEqualTo(404);
    }

    @Test
    void offersSlotsOnlyWhereWeDeliver() {
        Shopper far = shopper(newPincode());
        Reply none = get("/checkout/options?addressId=" + far.addressId(), far.token());
        assertThat(none.body().get("delivers").asBoolean()).isFalse();
        assertThat(none.body().get("slots")).isEmpty();

        Shopper near = shopperInNewZone();
        Reply options = get("/checkout/options?addressId=" + near.addressId(), near.token());
        assertThat(options.body().get("delivers").asBoolean()).isTrue();
        assertThat(options.body().get("slots").size()).isBetween(6, 7);
        assertThat(options.body().get("onlinePayment").asBoolean()).isTrue();
    }

    @Test
    void radiusZonesNeedAPinOnTheMap() {
        Map<String, Object> zone = zoneRequest();
        zone.put("radiusKm", 0.5);
        String id = post("/admin/delivery/zones", admin, zone).text("/id");
        String token = customerToken();
        Map<String, Object> address = addressIn(newPincode(), "Kerala");
        assertThat(delivers(token, address)).isFalse();
        // The test store is at 9.93, 76.26.
        address.putAll(Map.of("latitude", 9.932, "longitude", 76.261));
        assertThat(delivers(token, address)).isTrue();
        address.putAll(Map.of("latitude", 9.99, "longitude", 76.261));
        assertThat(delivers(token, address)).isFalse();
        zone.put("active", false);
        assertThat(put("/admin/delivery/zones/" + id, admin, zone).status()).isEqualTo(200);
    }

    private boolean delivers(String token, Map<String, Object> address) {
        String id = post("/customers/me/addresses", token, address).text("/id");
        return get("/checkout/options?addressId=" + id, token).body().get("delivers").asBoolean();
    }

    @Test
    void takesACouponOff() {
        Shopper asha = shopperInNewZone();
        String rice = goods(80, 20);
        addToCart(asha, rice, 2);
        String code = coupon(Map.of("discountType", "PERCENTAGE", "discountValue", 50, "maxDiscount", 100, "minPurchaseValue", 200));
        assertThat(useCoupon(asha, "NOSUCHCODE").code()).isEqualTo("COUPON_UNKNOWN");
        assertThat(useCoupon(asha, code).code()).isEqualTo("COUPON_NOT_USABLE");

        addToCart(asha, rice, 5);
        Reply cart = useCoupon(asha, code.toLowerCase());
        assertThat(cart.number("/discount")).isEqualTo(100);
        assertThat(cart.number("/total")).isEqualTo(300);

        // It stays in the cart when it stops working, and says why.
        cart = addToCart(asha, rice, 1);
        assertThat(cart.number("/discount")).isZero();
        assertThat(cart.text("/coupon/problem")).isNotBlank();
        assertThat(delete("/cart/coupon", asha.token()).body().hasNonNull("coupon")).isFalse();
    }

    @Test
    void onlyStaffWhoMayManageDeliveryAndCoupons() {
        String packer = signInStaff("PACKING_STAFF").text("/accessToken");
        assertThat(get("/admin/coupons", packer).status()).isEqualTo(403);
        assertThat(post("/admin/delivery/zones", packer, zoneRequest("682001")).status()).isEqualTo(403);
        assertThat(get("/admin/coupons", customerToken()).status()).isEqualTo(403);
    }
}
