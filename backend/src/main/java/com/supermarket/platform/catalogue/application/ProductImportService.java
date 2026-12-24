package com.supermarket.platform.catalogue.application;

import com.supermarket.platform.audit.application.AuditService;
import com.supermarket.platform.catalogue.application.ProductSheet.SheetRow;
import com.supermarket.platform.catalogue.domain.Brand;
import com.supermarket.platform.catalogue.domain.BrandRepository;
import com.supermarket.platform.catalogue.domain.Category;
import com.supermarket.platform.catalogue.domain.CategoryRepository;
import com.supermarket.platform.catalogue.domain.Product;
import com.supermarket.platform.catalogue.domain.Product.FoodType;
import com.supermarket.platform.catalogue.domain.ProductRepository;
import com.supermarket.platform.catalogue.domain.ProductVariant;
import com.supermarket.platform.catalogue.domain.ProductVariant.Unit;
import com.supermarket.platform.catalogue.domain.ProductVariantRepository;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates and updates many products from a spreadsheet with one row per size. A known SKU is updated, a new one is created.
 * Rows with the same product name and brand become sizes of one product. Either every row is saved or none is.
 */
@Service
public class ProductImportService {

    public static final List<String> COLUMNS = List.of("product_name", "category", "brand", "description", "hsn_code", "gst_rate",
            "cess_rate", "track_expiry", "food_type", "size", "sku", "barcode", "unit", "unit_quantity", "sold_by_weight",
            "weight_grams", "mrp", "selling_price", "max_per_order", "status");

    @Schema(name = "ProductImportError")
    public record RowError(int row, @Nullable String column, String message) {
    }

    /** @param saved false for a trial run, or when any row has an error */
    @Schema(name = "ProductImportResult")
    public record Result(int rows, int productsCreated, int variantsCreated, int variantsUpdated, boolean saved,
                         List<RowError> errors) {
    }

    private record ParsedRow(int number, Category category, String brand, Product.Details product, ProductVariant.Details size,
                             Product.Status status) {
        String productKey() {
            return key(product.name(), brand);
        }
    }

    private final ProductRepository products;
    private final ProductVariantRepository variants;
    private final CategoryRepository categories;
    private final BrandRepository brands;
    private final AuditService audit;

    ProductImportService(ProductRepository products, ProductVariantRepository variants, CategoryRepository categories,
                         BrandRepository brands, AuditService audit) {
        this.products = products;
        this.variants = variants;
        this.categories = categories;
        this.brands = brands;
        this.audit = audit;
    }

    @Transactional
    public Result importProducts(byte[] file, boolean trial) {
        List<SheetRow> sheet = ProductSheet.read(file);
        List<RowError> errors = new ArrayList<>();
        List<ParsedRow> rows = parse(sheet, errors);
        Map<String, ProductVariant> known = rows.isEmpty() ? Map.of()
                : variants.findByDetailsSkuIn(rows.stream().map(r -> r.size().sku()).toList()).stream()
                        .collect(Collectors.toMap(v -> v.getDetails().sku(), Function.identity()));
        checkCodes(rows, known, errors);

        // Grouping counts every new product once, however many of its sizes are in the file.
        Map<String, List<ParsedRow>> byProduct = rows.stream()
                .collect(Collectors.groupingBy(ParsedRow::productKey, LinkedHashMap::new, Collectors.toList()));
        int updated = known.size();
        int created = rows.size() - updated;
        Map<String, Product> existing = existingProducts(byProduct, known);
        int newProducts = (int) byProduct.keySet().stream().filter(key -> !existing.containsKey(key)).count();
        if (sheet.isEmpty()) {
            errors.add(new RowError(1, null, "The file has no products."));
        }
        if (trial || !errors.isEmpty()) {
            return new Result(sheet.size(), newProducts, created, updated, false, errors);
        }

        Map<String, Brand> brandCache = new HashMap<>();
        byProduct.forEach((key, sizes) -> save(existing.get(key), sizes, known, brandCache));
        audit.success("PRODUCTS_IMPORTED", "PRODUCT", null,
                Map.of("rows", rows.size(), "productsCreated", newProducts, "sizesCreated", created, "sizesUpdated", updated));
        return new Result(sheet.size(), newProducts, created, updated, true, errors);
    }

    private void save(Product product, List<ParsedRow> sizes, Map<String, ProductVariant> known, Map<String, Brand> brandCache) {
        ParsedRow first = sizes.getFirst();
        Brand brand = first.brand() == null ? null : brandCache.computeIfAbsent(first.brand().toLowerCase(Locale.ROOT),
                name -> brands.findByNameIgnoreCase(first.brand()).orElseGet(() ->
                        brands.save(new Brand(first.brand(), Slugs.unique(first.brand(), brands::existsBySlug)))));
        if (product == null) {
            product = products.save(new Product(Slugs.unique(first.product().name(), products::existsBySlug),
                    first.category(), brand, first.product()));
        } else {
            product.update(first.category(), brand, first.product());
        }
        for (ParsedRow row : sizes) {
            ProductVariant variant = known.get(row.size().sku());
            if (variant == null) {
                variant = new ProductVariant(product, row.size(), product.defaultVariant().isEmpty());
                product.getVariants().add(variant);
                // Written one at a time, so that sizes keep the order of the file.
                variants.saveAndFlush(variant);
            } else {
                variant.setDetails(row.size());
            }
        }
        product.setStatus(first.status());
    }

    /** Finds each group's product by the SKUs already in it, or else by name and brand. */
    private Map<String, Product> existingProducts(Map<String, List<ParsedRow>> byProduct, Map<String, ProductVariant> known) {
        Map<String, Product> found = new HashMap<>();
        byProduct.forEach((key, sizes) -> sizes.stream().map(row -> known.get(row.size().sku())).filter(v -> v != null).findFirst()
                .ifPresent(variant -> found.put(key, variant.getProduct())));
        Set<String> names = byProduct.values().stream().map(sizes -> sizes.getFirst().product().name().toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        if (!names.isEmpty()) {
            for (Product product : products.findByLowerNameIn(names)) {
                found.putIfAbsent(key(product.getDetails().name(),
                        product.getBrand() == null ? null : product.getBrand().getName()), product);
            }
        }
        return found;
    }

    private void checkCodes(List<ParsedRow> rows, Map<String, ProductVariant> known, List<RowError> errors) {
        Set<String> skus = new HashSet<>();
        Set<String> barcodes = new HashSet<>();
        Map<String, java.util.UUID> productOfKey = new HashMap<>();
        for (ParsedRow row : rows) {
            String sku = row.size().sku();
            String barcode = row.size().barcode();
            if (!skus.add(sku)) {
                errors.add(new RowError(row.number(), "sku", "is used twice in this file"));
            }
            ProductVariant current = known.get(sku);
            if (barcode != null) {
                boolean unchanged = current != null && barcode.equals(current.getDetails().barcode());
                if (!barcodes.add(barcode)) {
                    errors.add(new RowError(row.number(), "barcode", "is used twice in this file"));
                } else if (!unchanged && variants.existsByDetailsBarcode(barcode)) {
                    errors.add(new RowError(row.number(), "barcode", "already belongs to another product"));
                }
            }
            if (current != null) {
                var previous = productOfKey.putIfAbsent(row.productKey(), current.getProduct().getId());
                if (previous != null && !previous.equals(current.getProduct().getId())) {
                    errors.add(new RowError(row.number(), "sku", "belongs to a different product from the rows with the same name"));
                }
            }
        }
    }

    private List<ParsedRow> parse(List<SheetRow> sheet, List<RowError> errors) {
        Map<String, Category> categoryIndex = new HashMap<>();
        categories.findAll().forEach(category -> {
            categoryIndex.put(category.getName().toLowerCase(Locale.ROOT), category);
            categoryIndex.put(category.getSlug(), category);
        });
        List<ParsedRow> rows = new ArrayList<>();
        Map<String, ParsedRow> firstOfProduct = new HashMap<>();
        for (SheetRow line : sheet) {
            int before = errors.size();
            var in = new RowReader(line, errors);
            // Later rows of a product may leave the product's own columns empty.
            ParsedRow first = in.has("product_name")
                    ? firstOfProduct.get(key(line.cells().get("product_name"), line.cells().get("brand"))) : null;
            String categoryName = first != null && !in.has("category") ? null : in.required("category", 100);
            Category category = first != null ? first.category() : null;
            if (categoryName != null) {
                category = categoryIndex.get(categoryName.toLowerCase(Locale.ROOT));
                if (category == null) {
                    in.fail("category", "does not exist: " + categoryName);
                }
            }
            String brand = in.text("brand", 80);
            Product.Details product = first != null ? first.product() : new Product.Details(
                    in.required("product_name", 200), in.text("description", 5000),
                    in.matching("hsn_code", "[0-9]{4,8}", "must be 4 to 8 digits"),
                    in.number("gst_rate", BigDecimal.ZERO, new BigDecimal(100), 2, true),
                    orZero(in.number("cess_rate", BigDecimal.ZERO, new BigDecimal(500), 2, false)),
                    in.flag("track_expiry"), in.choice("food_type", FoodType.class, null));
            BigDecimal mrp = in.number("mrp", new BigDecimal("0.01"), new BigDecimal(9_999_999), 2, true);
            BigDecimal price = in.number("selling_price", BigDecimal.ZERO, new BigDecimal(9_999_999), 2, false);
            if (mrp != null && price != null && price.compareTo(mrp) > 0) {
                in.fail("selling_price", "is above the MRP");
            }
            BigDecimal grams = in.number("weight_grams", BigDecimal.ONE, new BigDecimal(1_000_000), 0, false);
            var size = new ProductVariant.Details(in.required("size", 80),
                    in.matching("sku", "[A-Za-z0-9._/-]{1,40}", "may contain only letters, digits and . _ / -"),
                    in.matching("barcode", "[A-Za-z0-9-]{4,32}", "must be 4 to 32 letters or digits"),
                    in.choice("unit", Unit.class, "is required"),
                    in.number("unit_quantity", new BigDecimal("0.001"), new BigDecimal(100_000), 3, true),
                    in.flag("sold_by_weight"), grams == null ? null : grams.intValue(), mrp, price == null ? mrp : price,
                    in.number("max_per_order", new BigDecimal("0.001"), new BigDecimal(100_000), 3, false));
            if (size.sku() == null && !in.has("sku")) {
                in.fail("sku", "is required");
            }
            Product.Status status = first != null ? first.status() : in.choice("status", Product.Status.class, null);
            if (errors.size() == before) {
                var row = new ParsedRow(line.number(), category, brand, product, size,
                        status == null ? Product.Status.ACTIVE : status);
                rows.add(row);
                firstOfProduct.putIfAbsent(row.productKey(), row);
            }
        }
        return rows;
    }

    private static String key(String name, String brand) {
        return (name + "|" + (brand == null ? "" : brand)).toLowerCase(Locale.ROOT);
    }

    private static BigDecimal orZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    /** Reads the cells of one row and collects everything that is wrong with it, so people can fix a file in one go. */
    private record RowReader(SheetRow row, List<RowError> errors) {

        boolean has(String column) {
            return row.cells().containsKey(column);
        }

        void fail(String column, String message) {
            errors.add(new RowError(row.number(), column, message));
        }

        String text(String column, int maxLength) {
            String value = row.cells().get(column);
            if (value != null && value.length() > maxLength) {
                fail(column, "is longer than " + maxLength + " characters");
            }
            return value;
        }

        String required(String column, int maxLength) {
            if (!has(column)) {
                fail(column, "is required");
            }
            return text(column, maxLength);
        }

        String matching(String column, String pattern, String message) {
            String value = row.cells().get(column);
            if (value != null && !value.matches(pattern)) {
                fail(column, message);
            }
            return value;
        }

        BigDecimal number(String column, BigDecimal min, BigDecimal max, int decimals, boolean required) {
            String value = row.cells().get(column);
            if (value == null) {
                if (required) {
                    fail(column, "is required");
                }
                return null;
            }
            try {
                BigDecimal number = new BigDecimal(value.replace(",", ""));
                if (number.compareTo(min) < 0 || number.compareTo(max) > 0 || number.stripTrailingZeros().scale() > decimals) {
                    fail(column, "must be between " + min.toPlainString() + " and " + max.toPlainString()
                            + (decimals == 0 ? ", without decimals" : ", with at most " + decimals + " decimals"));
                }
                return number;
            } catch (NumberFormatException e) {
                fail(column, "is not a number: " + value);
                return null;
            }
        }

        boolean flag(String column) {
            String value = row.cells().getOrDefault(column, "no").toLowerCase(Locale.ROOT);
            if (Set.of("yes", "true", "1", "y").contains(value)) {
                return true;
            }
            if (!Set.of("no", "false", "0", "n").contains(value)) {
                fail(column, "must be yes or no");
            }
            return false;
        }

        <E extends Enum<E>> E choice(String column, Class<E> type, String messageWhenMissing) {
            String value = row.cells().get(column);
            if (value == null) {
                if (messageWhenMissing != null) {
                    fail(column, messageWhenMissing);
                }
                return null;
            }
            for (E option : type.getEnumConstants()) {
                if (option.name().equalsIgnoreCase(value.replaceAll("[ -]", "_"))) {
                    return option;
                }
            }
            fail(column, "must be one of " + String.join(", ",
                    java.util.Arrays.stream(type.getEnumConstants()).map(Enum::name).toList()));
            return null;
        }
    }
}
