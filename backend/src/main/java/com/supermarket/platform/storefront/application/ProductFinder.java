package com.supermarket.platform.storefront.application;

import com.supermarket.platform.catalogue.domain.Product.FoodType;
import com.supermarket.platform.catalogue.domain.ProductVariant.Unit;
import com.supermarket.platform.media.ImageStore;
import com.supermarket.platform.storefront.application.StorefrontViews.BrandView;
import com.supermarket.platform.storefront.application.StorefrontViews.CategoryRef;
import com.supermarket.platform.storefront.application.StorefrontViews.PictureView;
import com.supermarket.platform.storefront.application.StorefrontViews.ProductCard;
import com.supermarket.platform.storefront.application.StorefrontViews.ProductDetail;
import com.supermarket.platform.storefront.application.StorefrontViews.VariantView;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Finds products for customers. Written in SQL because search, stock and sales come from many tables at once. */
@Component
@Transactional(readOnly = true)
class ProductFinder {

    /** Null or empty fields do not filter. */
    record Criteria(String text, String categorySlug, List<String> brandSlugs, BigDecimal minPrice, BigDecimal maxPrice,
                    boolean inStockOnly, boolean onOfferOnly, List<FoodType> foodTypes, ProductSort sort) {
    }

    /** A product is live when it is active, has an active size, and no category above it is hidden. */
    private static final String LIVE_PRODUCTS = """
            from products p
            join categories c on c.id = p.category_id and c.active
            left join categories pc on pc.id = c.parent_id
            left join brands b on b.id = p.brand_id
            join lateral (
                select v.mrp, v.selling_price from product_variants v
                where v.product_id = p.id and v.active order by v.is_default desc, v.selling_price limit 1) price on true
            cross join lateral (
                select exists (select 1 from product_variants v join inventory i on i.variant_id = v.id
                               where v.product_id = p.id and v.active and i.on_hand_quantity > i.reserved_quantity) as in_stock) stock
            left join (
                select v.product_id, sum(oi.quantity) as sold, count(distinct oi.order_id) as orders
                from order_items oi
                join customer_orders o on o.id = oi.order_id
                join product_variants v on v.id = oi.variant_id
                where o.status not in ('CANCELLED', 'RETURNED', 'DELIVERY_FAILED') and o.created_at > now() - interval '30 days'
                group by v.product_id) sales on sales.product_id = p.id
            where p.status = 'ACTIVE' and (pc.id is null or pc.active)
            """;
    private static final String SEARCH_TEXT = "lower(p.name || ' ' || coalesce(b.name, '') || ' ' || c.name)";

    private final JdbcClient jdbc;
    private final ImageStore images;

    ProductFinder(JdbcClient jdbc, ImageStore images) {
        this.jdbc = jdbc;
        this.images = images;
    }

    /** Every word must appear somewhere. If nothing has them all, a close spelling will do: "tomatto" finds tomatoes. */
    Page<ProductCard> search(Criteria criteria, Pageable pageable) {
        Page<ProductCard> exact = search(criteria, false, pageable);
        boolean searching = hasText(criteria.text());
        return searching && exact.getTotalElements() == 0 ? search(criteria, true, pageable) : exact;
    }

    private Page<ProductCard> search(Criteria criteria, boolean fuzzy, Pageable pageable) {
        var where = new StringBuilder();
        Map<String, Object> params = new HashMap<>();
        String text = criteria.text() == null ? "" : criteria.text().trim().toLowerCase(Locale.ROOT);
        if (!text.isEmpty()) {
            String[] patterns = Arrays.stream(text.split("\\s+")).limit(8)
                    .map(word -> "%" + word.replaceAll("([\\\\%_])", "\\\\$1") + "%").toArray(String[]::new);
            where.append(fuzzy ? " and word_similarity(:text, " + SEARCH_TEXT + ") >= 0.5" : """
                     and (%s like all (cast(:words as text[]))
                          or exists (select 1 from product_variants v where v.product_id = p.id and v.active
                                     and (lower(v.sku) = :text or lower(v.barcode) = :text)))
                    """.formatted(SEARCH_TEXT));
            params.put("text", text);
            if (!fuzzy) {
                params.put("words", patterns);
            }
            params.put("prefix", patterns[0].substring(1));
        }
        if (hasText(criteria.categorySlug())) {
            where.append(" and (c.slug = :category or pc.slug = :category)");
            params.put("category", criteria.categorySlug());
        }
        if (criteria.brandSlugs() != null && !criteria.brandSlugs().isEmpty()) {
            where.append(" and b.slug in (:brands)");
            params.put("brands", criteria.brandSlugs());
        }
        if (criteria.minPrice() != null) {
            where.append(" and price.selling_price >= :minPrice");
            params.put("minPrice", criteria.minPrice());
        }
        if (criteria.maxPrice() != null) {
            where.append(" and price.selling_price <= :maxPrice");
            params.put("maxPrice", criteria.maxPrice());
        }
        if (criteria.inStockOnly()) {
            where.append(" and stock.in_stock");
        }
        if (criteria.onOfferOnly()) {
            where.append(" and price.selling_price < price.mrp");
        }
        if (criteria.foodTypes() != null && !criteria.foodTypes().isEmpty()) {
            where.append(" and p.food_type in (:foodTypes)");
            params.put("foodTypes", criteria.foodTypes().stream().map(Enum::name).toList());
        }
        long total = jdbc.sql("select count(*) " + LIVE_PRODUCTS + where).params(params).query(Long.class).single();
        if (total <= pageable.getOffset()) {
            return new PageImpl<>(List.of(), pageable, total);
        }
        params.put("limit", pageable.getPageSize());
        params.put("offset", pageable.getOffset());
        List<UUID> ids = jdbc.sql("select p.id " + LIVE_PRODUCTS + where + " order by " + order(criteria.sort(), !text.isEmpty())
                + ", p.name, p.id limit :limit offset :offset").params(params).query(UUID.class).list();
        return new PageImpl<>(cards(ids), pageable, total);
    }

    private static String order(ProductSort sort, boolean searching) {
        return switch (sort) {
            case PRICE_LOW -> "price.selling_price";
            case PRICE_HIGH -> "price.selling_price desc";
            case DISCOUNT -> "(price.mrp - price.selling_price) / price.mrp desc";
            case NEWEST -> "p.created_at desc";
            // Things people cannot buy go last. A name that starts with the search text goes first.
            case RELEVANCE -> searching
                    ? "stock.in_stock desc, lower(p.name) like :prefix desc, "
                            + "word_similarity(:text, lower(p.name)) desc, coalesce(sales.sold, 0) desc"
                    : "stock.in_stock desc, coalesce(sales.orders, 0) desc";
        };
    }

    List<ProductCard> bestSellers(int limit) {
        return cards(jdbc.sql("select p.id " + LIVE_PRODUCTS
                        + " and stock.in_stock and sales.orders > 0 order by sales.orders desc, sales.sold desc, p.id limit :limit")
                .param("limit", limit).query(UUID.class).list());
    }

    List<ProductCard> recentlyPurchased(UUID userId, int limit) {
        return purchased(userId, "", "max(o.created_at) desc", limit);
    }

    List<ProductCard> frequentlyOrdered(UUID userId, int limit) {
        return purchased(userId, "having count(distinct o.id) >= 2", "count(distinct o.id) desc, max(o.created_at) desc", limit);
    }

    private List<ProductCard> purchased(UUID userId, String having, String order, int limit) {
        return cards(jdbc.sql("""
                select v.product_id from customer_orders o
                join order_items oi on oi.order_id = o.id
                join product_variants v on v.id = oi.variant_id
                where o.user_id = :userId and o.status <> 'CANCELLED' and v.product_id in (select p.id %s)
                group by v.product_id %s order by %s, v.product_id limit :limit""".formatted(LIVE_PRODUCTS, having, order))
                .param("userId", userId).param("limit", limit).query(UUID.class).list());
    }

    /**
     * Popular things this customer has not bought, starting with the categories they shop in.
     *
     * @param allowed the food the household eats, or null for everything. Products that are not food always qualify.
     */
    List<ProductCard> recommended(UUID userId, Collection<FoodType> allowed, int limit) {
        Map<String, Object> params = new HashMap<>(Map.of("userId", userId, "limit", limit));
        String diet = "";
        if (allowed != null) {
            diet = " and (p.food_type is null or p.food_type in (:allowed))";
            params.put("allowed", allowed.stream().map(Enum::name).toList());
        }
        return cards(jdbc.sql("""
                with bought as (
                    select v.product_id, bp.category_id, count(distinct o.id) as times from customer_orders o
                    join order_items oi on oi.order_id = o.id
                    join product_variants v on v.id = oi.variant_id
                    join products bp on bp.id = v.product_id
                    where o.user_id = :userId and o.status <> 'CANCELLED' group by v.product_id, bp.category_id),
                liked as (select category_id, sum(times) as times from bought group by category_id)
                """ + "select p.id " + LIVE_PRODUCTS + """
                 and stock.in_stock and p.id not in (select product_id from bought)
                """ + diet + """
                 order by coalesce((select times from liked where liked.category_id = p.category_id), 0) desc,
                          coalesce(sales.orders, 0) desc, (price.mrp - price.selling_price) / price.mrp desc, p.id
                 limit :limit""").params(params).query(UUID.class).list());
    }

    /** From the same category, with the same brand's products last, because people usually compare across brands. */
    List<ProductCard> similar(UUID productId, int limit) {
        return cards(jdbc.sql("select p.id " + LIVE_PRODUCTS + """
                 and p.id <> :id and p.category_id = (select category_id from products where id = :id) and stock.in_stock
                 order by (p.brand_id is not distinct from (select brand_id from products where id = :id)),
                          coalesce(sales.orders, 0) desc, p.id limit :limit""")
                .param("id", productId).param("limit", limit).query(UUID.class).list());
    }

    Optional<ProductDetail> detail(String idOrSlug) {
        return jdbc.sql("""
                select p.id, p.slug, p.name, p.description, p.food_type, p.gst_rate, stock.in_stock,
                       b.id as brand_id, b.name as brand_name, b.slug as brand_slug,
                       c.name as category_name, c.slug as category_slug, pc.name as parent_name, pc.slug as parent_slug
                """ + LIVE_PRODUCTS + " and (p.slug = :key or cast(p.id as text) = :key)")
                .param("key", idOrSlug)
                .query((rs, n) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    UUID brandId = rs.getObject("brand_id", UUID.class);
                    String parentSlug = rs.getString("parent_slug");
                    return new ProductDetail(id, rs.getString("slug"), rs.getString("name"),
                            brandId == null ? null : new BrandView(brandId, rs.getString("brand_name"), rs.getString("brand_slug")),
                            new CategoryRef(rs.getString("category_name"), rs.getString("category_slug")),
                            parentSlug == null ? null : new CategoryRef(rs.getString("parent_name"), parentSlug),
                            rs.getString("description"), foodType(rs.getString("food_type")), rs.getBigDecimal("gst_rate"),
                            rs.getBoolean("in_stock"), pictures(id), variants(List.of(id)).getOrDefault(id, List.of()));
                }).optional();
    }

    private List<PictureView> pictures(UUID productId) {
        return jdbc.sql("""
                select object_key, alt_text, variant_id from product_images where product_id = :id order by sort_order, id""")
                .param("id", productId)
                .query((rs, n) -> {
                    var urls = images.urls(rs.getString("object_key"));
                    return new PictureView(urls.url(), urls.thumbnailUrl(), rs.getString("alt_text"),
                            rs.getObject("variant_id", UUID.class));
                }).list();
    }

    /** Loads the cards in the order of {@code ids}, with two queries however many there are. */
    private List<ProductCard> cards(List<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<VariantView>> sizes = variants(ids);
        Map<UUID, ProductCard> cards = jdbc.sql("""
                select p.id, p.slug, p.name, b.name as brand, p.food_type,
                       (select object_key from product_images i where i.product_id = p.id order by sort_order, id limit 1) as image
                from products p left join brands b on b.id = p.brand_id where p.id in (:ids)""")
                .param("ids", ids)
                .query((rs, n) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    List<VariantView> own = sizes.getOrDefault(id, List.of());
                    return new ProductCard(id, rs.getString("slug"), rs.getString("name"), rs.getString("brand"),
                            foodType(rs.getString("food_type")), images.urls(rs.getString("image")),
                            own.stream().anyMatch(v -> v.availableStock().signum() > 0), own);
                }).list().stream().collect(Collectors.toMap(ProductCard::id, card -> card));
        return ids.stream().map(cards::get).toList();
    }

    /** Active sizes, the default first and then from small to large. */
    private Map<UUID, List<VariantView>> variants(Collection<UUID> productIds) {
        Map<UUID, List<VariantView>> byProduct = new HashMap<>();
        jdbc.sql("""
                select v.*, greatest(coalesce(i.on_hand_quantity - i.reserved_quantity, 0), 0) as available,
                       (select min(b.expires_on) from inventory_batches b
                        where b.inventory_id = i.id and b.remaining_quantity > 0) as earliest_expiry
                from product_variants v left join inventory i on i.variant_id = v.id
                where v.product_id in (:ids) and v.active
                order by v.is_default desc, v.selling_price, v.id""")
                .param("ids", productIds)
                .query(rs -> {
                    BigDecimal mrp = rs.getBigDecimal("mrp");
                    BigDecimal price = rs.getBigDecimal("selling_price");
                    // Rounded down: never promise more than the customer gets.
                    int discount = mrp.subtract(price).multiply(BigDecimal.valueOf(100)).divide(mrp, 0, RoundingMode.DOWN).intValue();
                    byProduct.computeIfAbsent(rs.getObject("product_id", UUID.class), id -> new ArrayList<>()).add(new VariantView(
                            rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("sku"), rs.getString("barcode"),
                            Unit.valueOf(rs.getString("unit")), rs.getBigDecimal("unit_quantity"), rs.getBoolean("sold_by_weight"),
                            mrp, price, discount, rs.getBigDecimal("available"), rs.getBigDecimal("max_per_order"),
                            rs.getObject("earliest_expiry", LocalDate.class)));
                });
        return byProduct;
    }

    private static FoodType foodType(String value) {
        return value == null ? null : FoodType.valueOf(value);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
