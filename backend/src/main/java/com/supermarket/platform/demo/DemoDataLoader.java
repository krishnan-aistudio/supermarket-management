package com.supermarket.platform.demo;

import com.supermarket.platform.catalogue.application.BannerService;
import com.supermarket.platform.catalogue.application.CategoryService;
import com.supermarket.platform.catalogue.application.ProductImportService;
import com.supermarket.platform.catalogue.application.ProductService;
import com.supermarket.platform.catalogue.domain.Banner;
import com.supermarket.platform.catalogue.domain.Category;
import com.supermarket.platform.catalogue.domain.ProductVariant;
import com.supermarket.platform.catalogue.domain.ProductVariantRepository;
import com.supermarket.platform.common.config.BusinessDay;
import com.supermarket.platform.customer.application.CustomerService;
import com.supermarket.platform.customer.domain.CustomerAddress;
import com.supermarket.platform.delivery.application.ZoneService;
import com.supermarket.platform.delivery.domain.DeliveryZone;
import com.supermarket.platform.inventory.application.StockService;
import com.supermarket.platform.inventory.application.StockService.Receipt;
import com.supermarket.platform.inventory.domain.StockMovement;
import com.supermarket.platform.marketing.application.CouponService;
import com.supermarket.platform.marketing.domain.Coupon;
import com.supermarket.platform.store.application.StoreService;
import com.supermarket.platform.store.domain.Store;
import com.supermarket.platform.user.application.AccountService;
import com.supermarket.platform.user.application.AccountService.RegistrationDetails;
import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Fills an empty development database with a made-up shop, so that the apps have something to show. It goes through the same
 * services as real data. Never runs in production, or when there are already products.
 */
@Component
@Profile("!prod")
@ConditionalOnProperty("app.demo-data")
@Order(1)
class DemoDataLoader implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataLoader.class);
    /** Sign in with this number to see bought-before and recommended products. The code appears in the log. */
    static final String DEMO_CUSTOMER = "+919876543210";
    private static final String DEMO_COUPON = "NILA10";

    private final StoreService stores;
    private final CategoryService categories;
    private final ProductImportService importer;
    private final ProductService products;
    private final ProductVariantRepository variants;
    private final BannerService banners;
    private final StockService stock;
    private final AccountService accounts;
    private final CustomerService addresses;
    private final ZoneService zones;
    private final CouponService coupons;
    private final BusinessDay businessDay;
    private final JdbcClient jdbc;
    private final Clock clock;

    DemoDataLoader(StoreService stores, CategoryService categories, ProductImportService importer, ProductService products,
                   ProductVariantRepository variants, BannerService banners, StockService stock, AccountService accounts,
                   CustomerService addresses, ZoneService zones, CouponService coupons, BusinessDay businessDay, JdbcClient jdbc, Clock clock) {
        this.stores = stores;
        this.categories = categories;
        this.importer = importer;
        this.products = products;
        this.variants = variants;
        this.banners = banners;
        this.stock = stock;
        this.accounts = accounts;
        this.addresses = addresses;
        this.zones = zones;
        this.coupons = coupons;
        this.businessDay = businessDay;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments arguments) throws IOException {
        if (jdbc.sql("select exists (select 1 from products)").query(Boolean.class).single()) {
            return;
        }
        log.info("Loading demo data");
        stores.save(new Store.Details("Nila Supermarket", null, null, null, "14 Marine Drive", null, "Kochi", "32", "682031",
                new BigDecimal("9.977500"), new BigDecimal("76.277300")));
        for (Category category : categories.all()) {
            categories.setImage(category.getId(), image("category-" + category.getSlug()));
        }

        byte[] sheet = resource("demo/products.csv");
        var result = importer.importProducts(sheet, false);
        if (!result.saved()) {
            throw new IllegalStateException("The demo products are invalid: " + result.errors());
        }
        List<CSVRecord> rows;
        try (var parser = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).get()
                .parse(new StringReader(new String(sheet, StandardCharsets.UTF_8)))) {
            rows = parser.getRecords();
        }
        Map<String, ProductVariant> bySku = variants.findByDetailsSkuIn(rows.stream().map(r -> r.get("sku")).toList()).stream()
                .collect(Collectors.toMap(v -> v.getDetails().sku(), v -> v));
        for (CSVRecord row : rows) {
            ProductVariant variant = bySku.get(row.get("sku"));
            if (!row.get("image").isEmpty()) {
                products.addImage(variant.getProduct().getId(), null, null, image(row.get("image")));
            }
            addStock(variant, new BigDecimal(row.get("stock")));
        }

        banner("Vegetables that still snap", "banner-fresh", "vegetables", 1);
        banner("Milk, eggs, bread. Sorted.", "banner-breakfast", "dairy-products", 2);
        banner("Mangoes from ₹179 a kilo", "banner-summer", "fruits", 3);
        addPastOrders(addDelivery(), new ArrayList<>(bySku.values()));
        log.info("Demo shop is ready. Sign in as {} to see a customer with past orders, and use coupon {}", DEMO_CUSTOMER, DEMO_COUPON);
    }

    private void addStock(ProductVariant variant, BigDecimal quantity) {
        stock.setReorderLevel(variant.getId(), BigDecimal.TEN);
        if (quantity.signum() == 0) {
            return;
        }
        boolean expires = variant.getProduct().getDetails().trackExpiry();
        // Meat, milk and bread last days; packets last months.
        boolean fresh = List.of("dairy-products", "bakery", "meat-and-seafood", "fruits", "vegetables")
                .contains(variant.getProduct().getCategory().getSlug());
        var today = businessDay.today();
        stock.receive(variant.getId(), new Receipt(quantity, expires ? "DEMO-1" : null, null,
                expires ? today.plusDays(fresh ? 6 : 180) : null, null, null), StockMovement.Type.STOCK_IN, null, "Demo stock");
    }

    private void banner(String title, String picture, String category, int position) throws IOException {
        Instant now = clock.instant();
        banners.create(new Banner.Details(title, Banner.LinkType.CATEGORY, category, position, now, now.plus(3650, ChronoUnit.DAYS), true),
                image(picture));
    }

    /** Delivers in the middle of Kochi, four times a day. */
    private UUID addDelivery() {
        UUID zone = zones.create(new DeliveryZone.Details("Kochi", null, new BigDecimal(199), new BigDecimal(30), new BigDecimal(499), true,
                        new BigDecimal(60), true),
                IntStream.rangeClosed(682001, 682040).mapToObj(String::valueOf).toList()).getId();
        for (int hour : List.of(7, 10, 16, 19)) {
            zones.addSlots(zone, List.of(DayOfWeek.values()), LocalTime.of(hour, 0), LocalTime.of(hour + 2, 0), 60, 20);
        }
        Instant now = clock.instant();
        coupons.create(DEMO_COUPON, new Coupon.Details("10% off, up to ₹100, from ₹300", Coupon.DiscountType.PERCENTAGE, BigDecimal.TEN,
                new BigDecimal(100), new BigDecimal(300), false, null, 100, now, now.plus(3650, ChronoUnit.DAYS), true));
        return zone;
    }

    /** Delivered orders from the past month, for the sections that depend on sales. A fixed seed gives the same shop each time. */
    private void addPastOrders(UUID zone, List<ProductVariant> sizes) {
        sizes.sort(java.util.Comparator.comparing(v -> v.getDetails().sku()));
        var random = new Random(7);
        UUID store = stores.current().getId();
        List<UUID> customers = new ArrayList<>();
        UUID asha = accounts.createCustomer(DEMO_CUSTOMER, new RegistrationDetails("Asha Menon", null, null)).getId();
        addresses.addAddress(asha, new CustomerAddress.Details("Home", "Asha Menon", DEMO_CUSTOMER, "Flat 4B, Backwater Heights", "Marine Drive",
                null, "Kochi", "Kerala", "682031", null, null, null), true);
        customers.add(asha);
        for (int i = 1; i <= 5; i++) {
            customers.add(accounts.createCustomer("+91900000000" + i, new RegistrationDetails("Demo customer " + i, null, null)).getId());
        }
        List<ProductVariant> usual = List.copyOf(sizes.stream()
                .filter(v -> List.of("VEG-TOM-500", "DAI-MLK-500", "FRU-BAN-6", "BAK-BRD-400", "DAI-EGG-6", "VEG-ONI-1K")
                        .contains(v.getDetails().sku())).toList());
        for (int n = 0; n < 40; n++) {
            List<ProductVariant> basket = new ArrayList<>(usual.subList(0, 1 + random.nextInt(usual.size())));
            for (int i = 0; i < 4; i++) {
                ProductVariant extra = sizes.get(random.nextInt(sizes.size()));
                if (!basket.contains(extra)) {
                    basket.add(extra);
                }
            }
            placeOrder(store, zone, customers.get(n % customers.size()), n, basket);
        }
    }

    private void placeOrder(UUID store, UUID zone, UUID customer, int number, List<ProductVariant> basket) {
        BigDecimal total = basket.stream().map(v -> v.getDetails().sellingPrice()).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal tax = basket.stream().map(DemoDataLoader::taxIn).reduce(BigDecimal.ZERO, BigDecimal::add);
        var placedAt = java.sql.Timestamp.from(clock.instant().minus(number * 16L + 5, ChronoUnit.HOURS));
        UUID order = jdbc.sql("""
                insert into customer_orders (order_number, store_id, user_id, idempotency_key, status, payment_method, payment_status,
                    delivery_type, delivery_zone_id, recipient_name, recipient_phone, address_line1, city, state, pincode,
                    items_total, tax_total, grand_total, delivered_at, created_at)
                values (:number, :store, :customer, :number, 'DELIVERED', 'COD', 'PAID', 'EXPRESS', :zone, 'Demo customer',
                    '+919876543210', '12 Marine Drive', 'Kochi', 'Kerala', '682031', :total, :tax, :total, :at, :at) returning id""")
                .param("number", "DEMO-%03d".formatted(number)).param("store", store).param("customer", customer).param("zone", zone)
                .param("total", total).param("tax", tax).param("at", placedAt).query(UUID.class).single();
        for (ProductVariant variant : basket) {
            ProductVariant.Details d = variant.getDetails();
            jdbc.sql("""
                    insert into order_items (order_id, variant_id, product_name, variant_name, sku, quantity, mrp, unit_price,
                        gst_rate, tax_amount, line_total)
                    values (:order, :variant, :product, :size, :sku, 1, :mrp, :price, :rate, :tax, :price)""")
                    .param("order", order).param("variant", variant.getId()).param("product", variant.getProduct().getDetails().name())
                    .param("size", d.name()).param("sku", d.sku()).param("mrp", d.mrp()).param("price", d.sellingPrice())
                    .param("rate", variant.getProduct().getDetails().gstRate()).param("tax", taxIn(variant)).update();
        }
    }

    /** The GST already inside the price. */
    private static BigDecimal taxIn(ProductVariant variant) {
        BigDecimal rate = variant.getProduct().getDetails().gstRate();
        return variant.getDetails().sellingPrice().multiply(rate)
                .divide(rate.add(new BigDecimal(100)), 2, RoundingMode.HALF_UP);
    }

    private static byte[] image(String name) {
        return resource("demo/images/" + name + ".jpg");
    }

    private static byte[] resource(String path) {
        try {
            return new ClassPathResource(path).getContentAsByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
