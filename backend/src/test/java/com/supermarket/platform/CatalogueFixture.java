package com.supermarket.platform;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.jdbc.core.JdbcTemplate;

/** Sets up the store and makes products through the real admin API. Every name is unique, because tests share a database. */
abstract class CatalogueFixture extends IntegrationTest {

    protected record Made(String id, String slug, String name, List<String> variantIds, List<String> skus) {
        String variant() {
            return variantIds.getFirst();
        }
    }

    private static String sharedAdmin;
    /** Test classes with a setup of their own run against another database, which needs its own administrator. */
    private static JdbcTemplate sharedDatabase;
    protected String admin;

    @BeforeEach
    void signInAdminAndSetUpStore() {
        if (sharedDatabase != jdbc) {
            sharedDatabase = jdbc;
            sharedAdmin = adminToken();
            put("/admin/store", sharedAdmin, Map.of("name", "Test store", "addressLine1", "1 Main Road", "city", "Kochi",
                    "stateCode", "32", "pincode", "682001", "latitude", 9.93, "longitude", 76.26));
        }
        admin = sharedAdmin;
    }

    protected static String tag() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    protected String categoryId(String slug) {
        return jdbc.queryForObject("select id::text from categories where slug = ?", String.class, slug);
    }

    protected static Map<String, Object> size(String name, String sku, double mrp, double price) {
        return new HashMap<>(Map.of("name", name, "sku", sku, "unit", "PIECE", "unitQuantity", 1, "mrp", mrp, "sellingPrice", price));
    }

    protected Map<String, Object> product(String name, String category) {
        return new HashMap<>(Map.of("name", name, "categoryId", categoryId(category), "gstRate", 5));
    }

    /** A product on sale, with one size for each price. MRP is 100, or the price if that is more. */
    protected Made onSale(Map<String, Object> product, double... prices) {
        List<Map<String, Object>> sizes = new ArrayList<>();
        for (double price : prices) {
            sizes.add(size("Size " + (sizes.size() + 1), "SKU-" + tag(), Math.max(100, price), price));
        }
        Reply created = post("/admin/products", admin, Map.of("product", product, "variants", sizes));
        if (created.status() != 201) {
            throw new IllegalStateException(created.body().toString());
        }
        put("/admin/products/" + created.text("/id") + "/status", admin, Map.of("status", "ACTIVE"));
        List<String> ids = new ArrayList<>();
        List<String> skus = new ArrayList<>();
        created.body().get("variants").forEach(v -> {
            ids.add(v.get("id").asString());
            skus.add(v.get("sku").asString());
        });
        return new Made(created.text("/id"), created.text("/slug"), created.text("/name"), ids, skus);
    }

    protected Reply stockIn(String variantId, Object quantity) {
        return post("/admin/inventory/" + variantId + "/stock-in", admin, Map.of("quantity", quantity));
    }

    protected Reply stockIn(String variantId, Object quantity, String batch, String expiresOn) {
        return post("/admin/inventory/" + variantId + "/stock-in", admin,
                Map.of("quantity", quantity, "batchNumber", batch, "expiresOn", expiresOn));
    }

    protected static List<String> values(Reply reply, String array, String field) {
        List<String> found = new ArrayList<>();
        reply.body().at(array).forEach(item -> found.add(item.get(field).asString()));
        return found;
    }
}
