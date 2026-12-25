package com.supermarket.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

/** The rules that later phases rely on the database to enforce, whatever the application code does. */
class DatabaseGuaranteesIT extends IntegrationTest {

    private UUID store;
    private UUID variant;

    @BeforeEach
    void createStoreAndProduct() {
        String tag = UUID.randomUUID().toString().substring(0, 12);
        store = id("""
                insert into stores (code, name, address_line1, city, state_code, pincode, latitude, longitude)
                values (?, 'Test store', '1 Main Road', 'Kochi', '32', '682001', 9.93, 76.26) returning id""", tag);
        UUID product = id("""
                insert into products (category_id, name, slug, gst_rate)
                select id, 'Milk', ?, 5 from categories where slug = 'dairy-products' returning id""", tag);
        variant = id("""
                insert into product_variants (product_id, name, sku, unit, unit_quantity, mrp, selling_price)
                values (?, '1 L', ?, 'LITRE', 1, 60, 58) returning id""", product, tag);
    }

    @Test
    void hasEveryTableTheSpecificationNames() {
        List<String> tables = jdbc.queryForList("select tablename from pg_tables where schemaname = 'public'", String.class);
        assertThat(tables).contains("users", "roles", "permissions", "customer_profiles", "customer_addresses",
                "delivery_partners", "delivery_vehicles", "delivery_zones", "products", "categories", "brands",
                "product_variants", "inventory", "inventory_transactions", "suppliers", "purchase_orders", "shopping_carts",
                "cart_items", "customer_orders", "order_items", "order_status_history", "payments", "refunds",
                "delivery_assignments", "delivery_location_history", "delivery_proof", "coupons", "offers",
                "loyalty_transactions", "invoices", "pos_transactions", "notifications", "audit_logs");
    }

    @Test
    void stockCannotBeOversoldBySimultaneousBuyers() throws Exception {
        UUID inventory = id("insert into inventory (store_id, variant_id, on_hand_quantity) values (?, ?, 5) returning id",
                store, variant);
        Callable<Boolean> buyOne = () -> {
            try {
                jdbc.update("update inventory set reserved_quantity = reserved_quantity + 1 where id = ?", inventory);
                return true;
            } catch (DataIntegrityViolationException e) {
                return false;
            }
        };
        int sold = 0;
        try (var pool = Executors.newFixedThreadPool(10)) {
            for (var purchase : pool.invokeAll(java.util.Collections.nCopies(30, buyOne))) {
                sold += purchase.get() ? 1 : 0;
            }
        }
        assertThat(sold).isEqualTo(5);
    }

    @Test
    void anOrderCanHaveOnlyOneLiveDeliveryAssignment() {
        UUID order = createOrder("key-1");
        UUID first = createPartner();
        UUID second = createPartner();
        assign(order, first);
        assertThatThrownBy(() -> assign(order, second)).isInstanceOf(DataIntegrityViolationException.class);

        jdbc.update("update delivery_assignments set status = 'REJECTED' where order_id = ?", order);
        assign(order, second);
    }

    @Test
    void aRetriedCheckoutCannotCreateASecondOrder() {
        UUID customer = createUser(newPhone(), "CUSTOMER");
        createOrder(customer, "same-key");
        assertThatThrownBy(() -> createOrder(customer, "same-key")).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void sellingAboveMrpIsRefused() {
        assertThatThrownBy(() -> jdbc.update("update product_variants set selling_price = 61 where id = ?", variant))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void ledgersAreAppendOnly() {
        customerToken(); // Leaves audit rows behind.
        for (String table : List.of("audit_logs", "inventory_transactions", "order_status_history", "loyalty_transactions")) {
            assertThatThrownBy(() -> jdbc.update("delete from " + table)).hasMessageContaining("append-only");
        }
        assertThatThrownBy(() -> jdbc.update("update audit_logs set action = 'X'")).hasMessageContaining("append-only");
    }

    private UUID createOrder(String key) {
        return createOrder(createUser(newPhone(), "CUSTOMER"), key);
    }

    private UUID createOrder(UUID customer, String key) {
        UUID zone = id("insert into delivery_zones (store_id, name) values (?, ?) returning id", store, UUID.randomUUID().toString());
        return id("""
                insert into customer_orders (order_number, store_id, user_id, idempotency_key, payment_method, delivery_type,
                    delivery_zone_id, recipient_name, recipient_phone, address_line1, city, state, pincode,
                    items_total, tax_total, grand_total)
                values (?, ?, ?, ?, 'COD', 'EXPRESS', ?, 'Asha', '+919876543210', '12 Marine Drive', 'Kochi', 'Kerala',
                    '682001', 58, 2.76, 58) returning id""",
                UUID.randomUUID().toString().substring(0, 20), store, customer, key, zone);
    }

    private UUID createPartner() {
        String tag = UUID.randomUUID().toString().substring(0, 12);
        return id("""
                insert into delivery_partners (user_id, store_id, partner_code, licence_number, licence_expires_on)
                values (?, ?, ?, ?, current_date + 365) returning id""",
                createUser(newPhone(), "DELIVERY_PARTNER"), store, tag, tag);
    }

    private void assign(UUID order, UUID partner) {
        jdbc.update("insert into delivery_assignments (order_id, partner_id, assignment_method) values (?, ?, 'MANUAL')",
                order, partner);
    }

    private UUID id(String sql, Object... args) {
        return jdbc.queryForObject(sql, UUID.class, args);
    }
}
