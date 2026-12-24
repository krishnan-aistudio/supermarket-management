package com.supermarket.platform;

import static org.assertj.core.api.Assertions.assertThat;

import com.supermarket.platform.inventory.application.ExpiryJob;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class InventoryIT extends CatalogueFixture {

    private static final LocalDate TODAY = LocalDate.now(ZoneId.of("Asia/Kolkata"));

    @Autowired
    private ExpiryJob expiryJob;

    @Test
    void stockGoesInAndOutAndEveryMoveIsRecorded() {
        Made made = onSale(product("Biscuits " + tag(), "snacks"), 20);
        assertThat(stockIn(made.variant(), 10).number("/onHand")).isEqualTo(10);
        assertThat(stockOut(made.variant(), 3, "DAMAGED").number("/available")).isEqualTo(7);
        assertThat(count(made.variant(), 9).number("/onHand")).isEqualTo(9);

        Reply history = get("/admin/inventory/" + made.variant() + "/movements", admin);
        assertThat(values(history, "/items", "type")).containsExactly("ADJUSTMENT", "DAMAGED", "STOCK_IN");
        assertThat(history.number("/items/0/onHandChange")).isEqualTo(2);
        assertThat(history.number("/items/0/onHandAfter")).isEqualTo(9);
        assertThat(history.text("/items/0/createdBy")).isEqualTo("Test ADMIN");
    }

    @Test
    void whatExpiresFirstLeavesFirst() {
        Made made = expiring("Curd");
        assertThat(stockIn(made.variant(), 5).code()).isEqualTo("EXPIRY_REQUIRED");
        stockIn(made.variant(), 5, "LATER", TODAY.plusDays(20).toString());
        stockIn(made.variant(), 5, "SOONER", TODAY.plusDays(4).toString());
        assertThat(get("/admin/inventory/" + made.variant(), admin).text("/nextExpiry")).isEqualTo(TODAY.plusDays(4).toString());

        stockOut(made.variant(), 7, "STOCK_OUT");
        Reply batches = get("/admin/inventory/" + made.variant() + "/batches", admin);
        assertThat(values(batches, "", "batchNumber")).containsExactly("LATER");
        assertThat(batches.number("/0/remaining")).isEqualTo(3);
        assertThat(values(get("/admin/inventory/expiring?days=30", admin), "", "variantId")).contains(made.variant());

        assertThat(stockIn(made.variant(), 5, "LATER", TODAY.plusDays(21).toString()).code()).isEqualTo("BATCH_MISMATCH");
        assertThat(stockIn(made.variant(), 5, "OLD", TODAY.minusDays(1).toString()).code()).isEqualTo("ALREADY_EXPIRED");
        assertThat(count(made.variant(), 50).code()).isEqualTo("BATCH_REQUIRED");
    }

    @Test
    void expiredStockIsWrittenOffExceptWhatOrdersHold() {
        Made made = expiring("Paneer");
        stockIn(made.variant(), 5, "B1", TODAY.toString());
        stockIn(made.variant(), 4, "B2", TODAY.plusDays(9).toString());
        expiryJob.writeOffExpiredStock();
        assertThat(get("/admin/inventory/" + made.variant(), admin).number("/onHand")).isEqualTo(9);

        UUID variant = UUID.fromString(made.variant());
        jdbc.update("""
                update inventory_batches set expires_on = ? where batch_number = 'B1'
                and inventory_id = (select id from inventory where variant_id = ?)""", TODAY.minusDays(1), variant);
        jdbc.update("update inventory set reserved_quantity = 6 where variant_id = ?", variant);
        expiryJob.writeOffExpiredStock();
        assertThat(get("/admin/inventory/" + made.variant(), admin).number("/onHand")).isEqualTo(6);
        jdbc.update("update inventory set reserved_quantity = 0 where variant_id = ?", variant);
        expiryJob.writeOffExpiredStock();
        expiryJob.writeOffExpiredStock();
        assertThat(get("/admin/inventory/" + made.variant(), admin).number("/onHand")).isEqualTo(4);
    }

    @Test
    void stockPromisedToOrdersCannotBeTakenOut() {
        Made made = onSale(product("Tea " + tag(), "beverages"), 20);
        stockIn(made.variant(), 10);
        jdbc.update("update inventory set reserved_quantity = 8 where variant_id = ?", UUID.fromString(made.variant()));
        assertThat(stockOut(made.variant(), 3, "STOCK_OUT").code()).isEqualTo("INSUFFICIENT_STOCK");
        assertThat(count(made.variant(), 7).code()).isEqualTo("BELOW_RESERVED");
        assertThat(stockOut(made.variant(), 2, "STOCK_OUT").number("/available")).isZero();
    }

    @Test
    void simultaneousChangesAreNeverLost() throws Exception {
        Made made = onSale(product("Water " + tag(), "beverages"), 20);
        Callable<Integer> addOne = () -> stockIn(made.variant(), 1).status();
        try (var pool = Executors.newFixedThreadPool(8)) {
            for (var result : pool.invokeAll(Collections.nCopies(24, addOne))) {
                assertThat(result.get()).isEqualTo(200);
            }
            int taken = 0;
            Callable<Integer> takeOne = () -> stockOut(made.variant(), 1, "STOCK_OUT").status();
            for (var result : pool.invokeAll(Collections.nCopies(30, takeOne))) {
                taken += result.get() == 200 ? 1 : 0;
            }
            assertThat(taken).isEqualTo(24);
        }
        assertThat(get("/admin/inventory/" + made.variant(), admin).number("/onHand")).isZero();
        assertThat(jdbc.queryForObject("""
                select sum(on_hand_delta) from inventory_transactions t join inventory i on i.id = t.inventory_id
                where i.variant_id = ?""", Double.class, UUID.fromString(made.variant()))).isZero();
    }

    @Test
    void onlyLooseGoodsMoveInFractions() {
        Made packed = onSale(product("Chips " + tag(), "snacks"), 20);
        assertThat(stockIn(packed.variant(), 1.5).code()).isEqualTo("WHOLE_NUMBER_REQUIRED");
        Map<String, Object> loose = size("Loose", "SKU-" + tag(), 60, 50);
        loose.put("unit", "KG");
        loose.put("soldByWeight", true);
        Reply product = post("/admin/products", admin,
                Map.of("product", product("Okra " + tag(), "vegetables"), "variants", List.of(loose)));
        assertThat(stockIn(product.text("/variants/0/id"), 1.25).number("/onHand")).isEqualTo(1.25);
    }

    @Test
    void lowStockListsWhatIsAtItsReorderLevel() {
        String name = "Matches " + tag();
        Made made = onSale(product(name, "household-essentials"), 20);
        String query = "/admin/inventory?lowStock=true&search=" + name.replace(" ", "%20");
        assertThat(get(query, admin).number("/totalItems")).as("never stocked").isEqualTo(1);
        stockIn(made.variant(), 6);
        assertThat(get(query, admin).number("/totalItems")).isZero();
        put("/admin/inventory/" + made.variant() + "/reorder-level", admin, Map.of("reorderLevel", 6));
        assertThat(get(query, admin).number("/totalItems")).isEqualTo(1);
    }

    @Test
    void aPurchaseOrderFillsStockAsItArrives() {
        Made milk = expiring("Milk");
        Made soap = onSale(product("Soap " + tag(), "personal-care"), 20);
        String supplier = post("/admin/suppliers", admin, Map.of("name", "Supplier " + tag())).text("/id");
        Reply order = post("/admin/purchase-orders", admin, Map.of("supplierId", supplier, "items", List.of(
                Map.of("variantId", milk.variant(), "quantity", 10, "unitCost", 40.25),
                Map.of("variantId", soap.variant(), "quantity", 4, "unitCost", 25, "gstRate", 18))));
        assertThat(order.status()).isEqualTo(201);
        assertThat(order.number("/order/subtotal")).isEqualTo(502.5);
        assertThat(order.number("/order/taxTotal")).isEqualTo(38.13);
        assertThat(order.number("/order/grandTotal")).isEqualTo(540.63);
        String path = "/admin/purchase-orders/" + order.text("/order/id");

        Map<String, Object> milkLine = Map.of("variantId", milk.variant(), "quantity", 6, "batchNumber", "M1",
                "expiresOn", TODAY.plusDays(5).toString());
        Map<String, Object> delivery = Map.of("supplierInvoiceNumber", "INV-1", "items", List.of(milkLine));
        assertThat(post(path + "/receive", admin, delivery).code()).as("still a draft").isEqualTo("WRONG_STATUS");
        assertThat(post(path + "/place", admin, null).text("/order/status")).isEqualTo("ORDERED");
        assertThat(post(path + "/receive", admin, delivery).text("/order/status")).isEqualTo("PARTIALLY_RECEIVED");
        assertThat(get("/admin/inventory/" + milk.variant(), admin).number("/onHand")).isEqualTo(6);
        assertThat(post(path + "/receive", admin, delivery).code()).as("more than ordered").isEqualTo("MORE_THAN_ORDERED");
        assertThat(get("/admin/inventory/" + milk.variant(), admin).number("/onHand")).isEqualTo(6);
        assertThat(post(path + "/cancel", admin, null).code()).isEqualTo("WRONG_STATUS");

        Map<String, Object> rest = new HashMap<>(milkLine);
        rest.put("quantity", 4);
        Reply done = post(path + "/receive", admin,
                Map.of("items", List.of(rest, Map.of("variantId", soap.variant(), "quantity", 4))));
        assertThat(done.text("/order/status")).isEqualTo("RECEIVED");
        Reply movement = get("/admin/inventory/" + soap.variant() + "/movements", admin);
        assertThat(movement.text("/items/0/type")).isEqualTo("PURCHASE_IN");
        assertThat(movement.text("/items/0/referenceId")).isEqualTo(order.text("/order/id"));
    }

    @Test
    void aDraftOrderCanBeRewrittenAndAShortDeliveryClosed() {
        Made a = onSale(product("Pens " + tag(), "household-essentials"), 20);
        Made b = onSale(product("Tape " + tag(), "household-essentials"), 20);
        String supplier = post("/admin/suppliers", admin, Map.of("name", "Supplier " + tag())).text("/id");
        Map<String, Object> lineA = Map.of("variantId", a.variant(), "quantity", 5, "unitCost", 10);
        Map<String, Object> lineB = Map.of("variantId", b.variant(), "quantity", 5, "unitCost", 10);
        String path = "/admin/purchase-orders/"
                + post("/admin/purchase-orders", admin, Map.of("supplierId", supplier, "items", List.of(lineA))).text("/order/id");
        assertThat(put(path, admin, Map.of("supplierId", supplier, "items", List.of(lineA, lineB))).body().get("items")).hasSize(2);
        assertThat(put(path, admin, Map.of("supplierId", supplier, "items", List.of(lineA, lineA))).code()).isEqualTo("DUPLICATE_LINE");
        post(path + "/place", admin, null);
        post(path + "/receive", admin, Map.of("items", List.of(Map.of("variantId", a.variant(), "quantity", 2))));
        assertThat(post(path + "/close", admin, null).text("/order/status")).isEqualTo("RECEIVED");
        assertThat(get("/admin/purchase-orders?supplierId=" + supplier, admin).number("/totalItems")).isEqualTo(1);
    }

    @Test
    void stockIsForStockPeople() {
        Made made = onSale(product("Glue " + tag(), "household-essentials"), 20);
        String cashier = signInStaff("CASHIER").text("/accessToken");
        assertThat(get("/admin/inventory/" + made.variant(), cashier).status()).isEqualTo(200);
        assertThat(post("/admin/inventory/" + made.variant() + "/stock-in", cashier, Map.of("quantity", 1)).status()).isEqualTo(403);
        assertThat(get("/admin/suppliers", cashier).status()).isEqualTo(403);
        assertThat(get("/admin/inventory", customerToken()).status()).isEqualTo(403);
    }

    private Made expiring(String name) {
        Map<String, Object> product = product(name + " " + tag(), "dairy-products");
        product.put("trackExpiry", true);
        return onSale(product, 60);
    }

    private Reply stockOut(String variant, Object quantity, String type) {
        return post("/admin/inventory/" + variant + "/stock-out", admin, Map.of("quantity", quantity, "type", type, "reason", "test"));
    }

    private Reply count(String variant, Object quantity) {
        return post("/admin/inventory/" + variant + "/count", admin, Map.of("countedQuantity", quantity, "reason", "test"));
    }
}
