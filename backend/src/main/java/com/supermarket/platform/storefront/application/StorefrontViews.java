package com.supermarket.platform.storefront.application;

import com.supermarket.platform.catalogue.domain.Banner;
import com.supermarket.platform.catalogue.domain.Product.FoodType;
import com.supermarket.platform.catalogue.domain.ProductVariant.Unit;
import com.supermarket.platform.media.ImageStore.ImageUrls;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** What customers see. Nothing here reveals costs, suppliers or drafts. */
public final class StorefrontViews {

    private StorefrontViews() {
    }

    public record CategoryView(UUID id, String name, String slug, @Nullable ImageUrls image, List<CategoryView> children) {
    }

    public record BrandView(UUID id, String name, String slug) {
    }

    @Schema(description = "One size of a product, with its price and stock")
    public record VariantView(UUID id, String name, String sku, @Nullable String barcode, Unit unit, BigDecimal unitQuantity,
                              boolean soldByWeight, BigDecimal mrp, BigDecimal sellingPrice, int discountPercent,
                              BigDecimal availableStock, @Nullable BigDecimal maxPerOrder, @Nullable LocalDate earliestExpiry) {
    }

    @Schema(description = "A product in a list. The first size is the one to show.")
    public record ProductCard(UUID id, String slug, String name, @Nullable String brand, @Nullable FoodType foodType,
                              @Nullable ImageUrls image, boolean inStock, List<VariantView> variants) {
    }

    public record PictureView(String url, String thumbnailUrl, String altText, @Nullable UUID variantId) {
    }

    public record CategoryRef(String name, String slug) {
    }

    public record ProductDetail(UUID id, String slug, String name, @Nullable BrandView brand, CategoryRef category,
                                @Nullable CategoryRef parentCategory, @Nullable String description, @Nullable FoodType foodType,
                                BigDecimal gstRate, boolean inStock, List<PictureView> images, List<VariantView> variants) {
    }

    public record BannerView(UUID id, String title, Banner.LinkType linkType, @Nullable String linkValue, ImageUrls image) {
    }

    public record HomeView(List<BannerView> banners, List<CategoryView> categories, List<ProductCard> todaysOffers,
                           List<ProductCard> bestSellers) {
    }

    public record PersonalHomeView(List<ProductCard> recentlyPurchased, List<ProductCard> frequentlyOrdered,
                                   List<ProductCard> recommended) {
    }
}
