package com.supermarket.platform.storefront.application;

import com.supermarket.platform.catalogue.domain.Product.FoodType;
import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.customer.application.CustomerService;
import com.supermarket.platform.customer.domain.CustomerProfile.DietaryPreference;
import com.supermarket.platform.catalogue.domain.Banner;
import com.supermarket.platform.media.ImageStore;
import com.supermarket.platform.storefront.application.ProductFinder.Criteria;
import com.supermarket.platform.storefront.application.StorefrontViews.BannerView;
import com.supermarket.platform.storefront.application.StorefrontViews.BrandView;
import com.supermarket.platform.storefront.application.StorefrontViews.CategoryView;
import com.supermarket.platform.storefront.application.StorefrontViews.HomeView;
import com.supermarket.platform.storefront.application.StorefrontViews.PersonalHomeView;
import com.supermarket.platform.storefront.application.StorefrontViews.ProductCard;
import com.supermarket.platform.storefront.application.StorefrontViews.ProductDetail;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Everything a customer browses. */
@Service
@Transactional(readOnly = true)
public class StorefrontService {

    /** Null or empty fields do not filter. */
    public record Search(String text, String category, List<String> brands, BigDecimal minPrice, BigDecimal maxPrice,
                         boolean inStock, boolean onOffer, List<FoodType> foodTypes, ProductSort sort) {
    }

    private static final int SECTION_SIZE = 12;

    private final ProductFinder finder;
    private final CustomerService customers;
    private final HomeCache cache;
    private final ImageStore images;
    private final JdbcClient jdbc;
    private final Clock clock;

    StorefrontService(ProductFinder finder, CustomerService customers, HomeCache cache, ImageStore images, JdbcClient jdbc,
                      Clock clock) {
        this.finder = finder;
        this.customers = customers;
        this.cache = cache;
        this.images = images;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** The same for everybody, so it is worked out at most once per cache period. */
    public HomeView home() {
        return cache.get(() -> new HomeView(banners(), categories(),
                finder.search(new Criteria(null, null, null, null, null, true, true, null, ProductSort.DISCOUNT),
                        PageRequest.ofSize(SECTION_SIZE)).getContent(),
                finder.bestSellers(SECTION_SIZE)));
    }

    public PersonalHomeView personalHome(UUID userId) {
        DietaryPreference diet = customers.profile(userId).getDietaryPreference();
        return new PersonalHomeView(finder.recentlyPurchased(userId, SECTION_SIZE), finder.frequentlyOrdered(userId, SECTION_SIZE),
                finder.recommended(userId, allowedFood(diet), SECTION_SIZE));
    }

    public Page<ProductCard> search(Search s, Pageable pageable) {
        return finder.search(new Criteria(s.text(), s.category(), s.brands(), s.minPrice(), s.maxPrice(), s.inStock(), s.onOffer(),
                s.foodTypes(), s.sort()), pageable);
    }

    public ProductDetail product(String idOrSlug) {
        return finder.detail(idOrSlug).orElseThrow(() -> ApiException.notFound("This product is not available."));
    }

    public List<ProductCard> similar(String idOrSlug) {
        return finder.similar(product(idOrSlug).id(), SECTION_SIZE);
    }

    /** Active categories as a tree. A child of a hidden category is hidden with it. */
    public List<CategoryView> categories() {
        record Row(UUID id, UUID parentId, String name, String slug, String imageKey) {
        }
        List<Row> rows = jdbc.sql("select id, parent_id, name, slug, image_key from categories where active order by sort_order, name")
                .query(Row.class).list();
        Map<UUID, List<CategoryView>> children = new HashMap<>();
        rows.stream().filter(r -> r.parentId() != null).forEach(r -> children.computeIfAbsent(r.parentId(), id -> new ArrayList<>())
                .add(new CategoryView(r.id(), r.name(), r.slug(), images.urls(r.imageKey()), List.of())));
        return rows.stream().filter(r -> r.parentId() == null).map(r -> new CategoryView(r.id(), r.name(), r.slug(),
                images.urls(r.imageKey()), children.getOrDefault(r.id(), List.of()))).toList();
    }

    /** Brands with something on sale, in one category or everywhere. */
    public List<BrandView> brands(String categorySlug) {
        return jdbc.sql("""
                select b.id, b.name, b.slug from brands b
                where b.active and exists (
                    select 1 from products p join categories c on c.id = p.category_id left join categories pc on pc.id = c.parent_id
                    where p.brand_id = b.id and p.status = 'ACTIVE' and c.active and (pc.id is null or pc.active)
                      and (cast(:category as text) is null or c.slug = :category or pc.slug = :category))
                order by b.name""").param("category", categorySlug).query(BrandView.class).list();
    }

    private List<BannerView> banners() {
        return jdbc.sql("""
                select id, title, link_type, link_value, image_key from banners
                where active and starts_at <= :now and ends_at > :now order by sort_order, created_at desc limit 10""")
                .param("now", Timestamp.from(clock.instant()))
                .query((rs, n) -> new BannerView(rs.getObject("id", UUID.class), rs.getString("title"),
                        Banner.LinkType.valueOf(rs.getString("link_type")), rs.getString("link_value"),
                        images.urls(rs.getString("image_key")))).list();
    }

    private static Set<FoodType> allowedFood(DietaryPreference diet) {
        return switch (diet) {
            case NONE -> null;
            case VEGAN -> Set.of(FoodType.VEGAN);
            // The catalogue does not record onion, garlic and root vegetables, so Jain households see all vegetarian food.
            case VEGETARIAN, JAIN -> Set.of(FoodType.VEGAN, FoodType.VEG);
            case EGGETARIAN -> Set.of(FoodType.VEGAN, FoodType.VEG, FoodType.EGG);
        };
    }
}
