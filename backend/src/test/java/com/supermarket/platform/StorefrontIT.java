package com.supermarket.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class StorefrontIT extends CatalogueFixture {

    @Test
    void anyoneCanBrowseWithoutSigningIn() {
        for (String path : List.of("/home", "/store", "/categories", "/brands", "/products")) {
            assertThat(get(path, null).status()).as(path).isEqualTo(200);
        }
        assertThat(get("/categories", null).body().size()).isGreaterThanOrEqualTo(12);
        assertThat(get("/home/personal", null).status()).isEqualTo(401);
        assertThat(get("/home/personal", admin).status()).isEqualTo(403);
    }

    @Test
    void searchForgivesSpellingAndNeedsEveryWord() {
        String t = tag();
        Made made = onSale(product("Zucchini " + t, "vegetables"), 90);
        assertThat(search("q=zuchini")).contains(made.slug());
        assertThat(search("q=" + encode("vegetables " + t))).containsExactly(made.slug());
        assertThat(search("q=" + made.skus().getFirst())).containsExactly(made.slug());
        assertThat(search("q=" + encode("100%"))).doesNotContain(made.slug());
        assertThat(get("/products?q=" + "x".repeat(101), null).status()).isEqualTo(400);
    }

    @Test
    void filtersAndSortsWorkTogether() {
        String category = post("/admin/categories", admin, Map.of("name", "Shelf " + tag())).text("/slug");
        Reply brand = post("/admin/brands", admin, Map.of("name", "Brand " + tag()));
        Map<String, Object> branded = product("Alpha", category);
        branded.putAll(Map.of("brandId", brand.text("/id"), "foodType", "VEG"));
        Made alpha = onSale(branded, 40);
        Made beta = onSale(product("Beta", category), 100);
        Made gamma = onSale(product("Gamma", category), 70);
        stockIn(beta.variant(), 1);
        stockIn(gamma.variant(), 1);
        String in = "category=" + category;
        assertThat(search(in + "&sort=PRICE_LOW")).containsExactly(alpha.slug(), gamma.slug(), beta.slug());
        assertThat(search(in + "&sort=PRICE_HIGH")).containsExactly(beta.slug(), gamma.slug(), alpha.slug());
        assertThat(search(in + "&sort=DISCOUNT")).containsExactly(alpha.slug(), gamma.slug(), beta.slug());
        assertThat(search(in + "&sort=NEWEST")).containsExactly(gamma.slug(), beta.slug(), alpha.slug());
        assertThat(search(in)).as("sold out goes last").endsWith(alpha.slug());
        assertThat(search(in + "&onOffer=true&inStock=true")).containsExactly(gamma.slug());
        assertThat(search(in + "&minPrice=50&maxPrice=80")).containsExactly(gamma.slug());
        assertThat(search(in + "&foodType=VEG")).containsExactly(alpha.slug());
        assertThat(search(in + "&brand=" + brand.text("/slug"))).containsExactly(alpha.slug());
        assertThat(values(get("/brands?" + in, null), "", "id")).containsExactly(brand.text("/id"));

        Reply page = get("/products?" + in + "&size=2&page=1", null);
        assertThat(page.number("/totalItems")).isEqualTo(3);
        assertThat(page.body().get("items")).hasSize(1);
    }

    @Test
    void theProductPageShowsPriceStockAndExpiry() {
        Map<String, Object> details = product("Yoghurt " + tag(), "dairy-products");
        details.putAll(Map.of("trackExpiry", true, "description", "Thick and mild."));
        Made made = onSale(details, 66.5, 50);
        String expiry = LocalDate.now().plusDays(12).toString();
        stockIn(made.variant(), 7, "Y1", expiry);
        jdbc.update("update inventory set reserved_quantity = 2 where variant_id = ?", UUID.fromString(made.variant()));

        Reply shown = get("/products/" + made.slug(), null);
        assertThat(shown.text("/description")).isEqualTo("Thick and mild.");
        assertThat(shown.text("/category/slug")).isEqualTo("dairy-products");
        assertThat(shown.number("/variants/0/availableStock")).as("5 of 7 are free").isEqualTo(5);
        assertThat(shown.number("/variants/0/discountPercent")).as("33.5 rounds down").isEqualTo(33);
        assertThat(shown.text("/variants/0/earliestExpiry")).isEqualTo(expiry);
        assertThat(shown.number("/variants/1/availableStock")).isZero();
        assertThat(shown.body().toString()).doesNotContain("unitCost", "hsnCode", "createdBy");
    }

    @Test
    void theHomePageLearnsFromWhatTheCustomerBuys() {
        String category = post("/admin/categories", admin, Map.of("name", "Aisle " + tag())).text("/slug");
        Map<String, Object> meat = product("Ham", category);
        meat.put("foodType", "NON_VEG");
        Made ham = stocked(onSale(meat, 90));
        Made bread = stocked(onSale(product("Loaf", category), 90));
        Made jam = stocked(onSale(product("Jam", category), 90));
        Made cheese = stocked(onSale(product("Cheese", category), 90));

        Reply customer = signInWithOtp(newPhone());
        String token = customer.text("/accessToken");
        UUID user = UUID.fromString(customer.text("/user/id"));
        assertThat(get("/home/personal", token).body().get("recentlyPurchased")).isEmpty();

        order(user, "DELIVERED", 3, bread);
        order(user, "DELIVERED", 2, bread, jam);
        order(user, "CANCELLED", 1, cheese);
        Reply home = get("/home/personal", token);
        assertThat(values(home, "/recentlyPurchased", "slug")).containsExactlyInAnyOrder(jam.slug(), bread.slug());
        assertThat(values(home, "/frequentlyOrdered", "slug")).containsExactly(bread.slug());
        assertThat(values(home, "/recommended", "slug")).contains(ham.slug(), cheese.slug()).doesNotContain(bread.slug(), jam.slug());
        assertThat(values(get("/home", null), "/bestSellers", "slug")).contains(bread.slug()).doesNotContain(cheese.slug());

        put("/customers/me/preferences", token, Map.of("dietaryPreference", "VEGETARIAN", "allergies", List.of(),
                "substitutionPolicy", "ASK", "marketingOptIn", false));
        assertThat(values(get("/home/personal", token), "/recommended", "slug")).contains(cheese.slug()).doesNotContain(ham.slug());
        assertThat(values(get("/products/" + jam.slug() + "/similar", null), "", "slug")).contains(cheese.slug()).doesNotContain(jam.slug());
    }

    private Made stocked(Made made) {
        stockIn(made.variant(), 50);
        return made;
    }

    private void order(UUID user, String status, int daysAgo, Made... products) {
        UUID store = jdbc.queryForObject("select id from stores where code = 'MAIN'", UUID.class);
        UUID zone = jdbc.queryForObject("insert into delivery_zones (store_id, name) values (?, ?) returning id", UUID.class, store, tag());
        UUID order = jdbc.queryForObject("""
                insert into customer_orders (order_number, store_id, user_id, idempotency_key, status, payment_method, delivery_type,
                    delivery_zone_id, recipient_name, recipient_phone, address_line1, city, state, pincode,
                    items_total, tax_total, grand_total, created_at)
                values (?, ?, ?, ?, ?, 'COD', 'EXPRESS', ?, 'Asha', '+919876543210', '12 Marine Drive', 'Kochi', 'Kerala',
                    '682001', 90, 4, 90, now() - make_interval(days => ?)) returning id""", UUID.class,
                tag() + tag(), store, user, tag(), status, zone, daysAgo);
        for (Made product : products) {
            jdbc.update("""
                    insert into order_items (order_id, variant_id, product_name, variant_name, sku, quantity, mrp, unit_price, gst_rate,
                        tax_amount, line_total) values (?, ?, 'x', 'x', 'x', 1, 100, 90, 5, 4, 90)""",
                    order, UUID.fromString(product.variant()));
        }
    }

    private List<String> search(String query) {
        return values(get("/products?" + query, null), "/items", "slug");
    }

    private static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }
}
