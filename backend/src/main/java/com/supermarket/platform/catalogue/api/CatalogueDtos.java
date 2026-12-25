package com.supermarket.platform.catalogue.api;

import com.supermarket.platform.catalogue.domain.Banner;
import com.supermarket.platform.catalogue.domain.Brand;
import com.supermarket.platform.catalogue.domain.Category;
import com.supermarket.platform.catalogue.domain.Product;
import com.supermarket.platform.catalogue.domain.ProductImage;
import com.supermarket.platform.catalogue.domain.ProductVariant;
import com.supermarket.platform.media.ImageStore;
import com.supermarket.platform.media.ImageStore.ImageUrls;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

final class CatalogueDtos {

    private CatalogueDtos() {
    }

    record CategoryRequest(@NotBlank @Size(max = 80) String name, UUID parentId, int sortOrder,
                           @Schema(description = "Ignored when creating") Boolean active) {
    }

    record CategoryAdminResponse(UUID id, @Nullable UUID parentId, String name, String slug, int sortOrder, boolean active,
                                 @Nullable ImageUrls image) {
        static CategoryAdminResponse of(Category c, ImageStore images) {
            return new CategoryAdminResponse(c.getId(), c.getParentId(), c.getName(), c.getSlug(), c.getSortOrder(), c.isActive(),
                    images.urls(c.getImageKey()));
        }
    }

    record BrandRequest(@NotBlank @Size(max = 80) String name, @Schema(description = "Ignored when creating") Boolean active) {
    }

    record BrandAdminResponse(UUID id, String name, String slug, boolean active, @Nullable ImageUrls logo) {
        static BrandAdminResponse of(Brand b, ImageStore images) {
            return new BrandAdminResponse(b.getId(), b.getName(), b.getSlug(), b.isActive(), images.urls(b.getLogoKey()));
        }
    }

    record ProductRequest(
            @NotNull UUID categoryId, UUID brandId,
            @NotBlank @Size(max = 200) String name,
            @Size(max = 5000) String description,
            @Pattern(regexp = "[0-9]{4,8}", message = "must be 4 to 8 digits") String hsnCode,
            @NotNull @DecimalMin("0") @DecimalMax("100") @Digits(integer = 3, fraction = 2) BigDecimal gstRate,
            @DecimalMin("0") @DecimalMax("500") @Digits(integer = 3, fraction = 2) BigDecimal cessRate,
            @Schema(description = "Every delivery of this product must then carry an expiry date") boolean trackExpiry,
            @Schema(description = "Leave out when it is not food") Product.FoodType foodType) {

        Product.Details toDetails() {
            return new Product.Details(name.trim(), description, hsnCode, gstRate, cessRate == null ? BigDecimal.ZERO : cessRate,
                    trackExpiry, foodType);
        }
    }

    record VariantRequest(
            @NotBlank @Size(max = 80) @Schema(example = "500 g") String name,
            @NotNull @Pattern(regexp = "[A-Za-z0-9._/-]{1,40}", message = "may contain only letters, digits and . _ / -") String sku,
            @Pattern(regexp = "[A-Za-z0-9-]{4,32}", message = "must be 4 to 32 letters or digits")
            @Schema(example = "8901234567890") String barcode,
            @NotNull ProductVariant.Unit unit,
            @NotNull @Positive @Digits(integer = 9, fraction = 3)
            @Schema(description = "How much of the unit the price buys", example = "500") BigDecimal unitQuantity,
            @Schema(description = "Loose goods, which may be sold in fractions") boolean soldByWeight,
            @Positive @Max(1_000_000) Integer weightGrams,
            @NotNull @Positive @Digits(integer = 10, fraction = 2) BigDecimal mrp,
            @NotNull @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal sellingPrice,
            @Positive @Digits(integer = 9, fraction = 3) BigDecimal maxPerOrder,
            boolean makeDefault) {

        @AssertTrue(message = "must not be above the MRP")
        @Schema(hidden = true)
        boolean isSellingPriceLegal() {
            return mrp == null || sellingPrice == null || sellingPrice.compareTo(mrp) <= 0;
        }

        ProductVariant.Details toDetails() {
            return new ProductVariant.Details(name.trim(), sku, barcode, unit, unitQuantity, soldByWeight, weightGrams, mrp,
                    sellingPrice, maxPerOrder);
        }
    }

    record CreateProductRequest(
            @NotNull @Valid ProductRequest product,
            @NotEmpty @Size(max = 50) @Schema(description = "The first one is the default") List<@Valid @NotNull VariantRequest> variants) {
    }

    record StatusRequest(@NotNull Product.Status status) {
    }

    record ImageOrderRequest(@NotEmpty @Size(max = 50) List<@NotNull UUID> imageIds) {
    }

    record ActiveRequest(@NotNull Boolean active) {
    }

    record NamedRef(UUID id, String name) {
    }

    record VariantAdminResponse(UUID id, String name, String sku, @Nullable String barcode, ProductVariant.Unit unit,
                                BigDecimal unitQuantity, boolean soldByWeight, @Nullable Integer weightGrams, BigDecimal mrp,
                                BigDecimal sellingPrice, @Nullable BigDecimal maxPerOrder, boolean isDefault, boolean active) {
        static VariantAdminResponse of(ProductVariant v) {
            ProductVariant.Details d = v.getDetails();
            return new VariantAdminResponse(v.getId(), d.name(), d.sku(), d.barcode(), d.unit(), d.unitQuantity(), d.soldByWeight(),
                    d.weightGrams(), d.mrp(), d.sellingPrice(), d.maxPerOrder(), v.isDefaultVariant(), v.isActive());
        }
    }

    record ImageAdminResponse(UUID id, @Nullable UUID variantId, String url, String thumbnailUrl, String altText) {
        static ImageAdminResponse of(ProductImage image, ImageStore images) {
            ImageUrls urls = images.urls(image.getObjectKey());
            return new ImageAdminResponse(image.getId(), image.getVariantId(), urls.url(), urls.thumbnailUrl(), image.getAltText());
        }
    }

    record ProductAdminResponse(UUID id, String slug, NamedRef category, @Nullable NamedRef brand, String name,
                                @Nullable String description, @Nullable String hsnCode, BigDecimal gstRate, BigDecimal cessRate,
                                boolean trackExpiry, Product.@Nullable FoodType foodType, Product.Status status,
                                List<VariantAdminResponse> variants, List<ImageAdminResponse> images,
                                Instant createdAt, Instant updatedAt) {
        static ProductAdminResponse of(Product p, ImageStore images) {
            Product.Details d = p.getDetails();
            return new ProductAdminResponse(p.getId(), p.getSlug(), new NamedRef(p.getCategory().getId(), p.getCategory().getName()),
                    p.getBrand() == null ? null : new NamedRef(p.getBrand().getId(), p.getBrand().getName()),
                    d.name(), d.description(), d.hsnCode(), d.gstRate(), d.cessRate(), d.trackExpiry(), d.foodType(), p.getStatus(),
                    p.getVariants().stream().map(VariantAdminResponse::of).toList(),
                    p.getImages().stream().map(i -> ImageAdminResponse.of(i, images)).toList(), p.getCreatedAt(), p.getUpdatedAt());
        }
    }

    record BannerRequest(
            @NotBlank @Size(max = 120) String title,
            @NotNull Banner.LinkType linkType,
            @Size(max = 300) @Schema(description = "The slug of the category or product, or an https address") String linkValue,
            int sortOrder, @NotNull Instant startsAt, @NotNull Instant endsAt, @NotNull Boolean active) {

        @AssertTrue(message = "must be after startsAt")
        @Schema(hidden = true)
        boolean isEndsAtLater() {
            return startsAt == null || endsAt == null || endsAt.isAfter(startsAt);
        }

        @AssertTrue(message = "must be given for this kind of link. Web addresses must start with https://")
        @Schema(hidden = true)
        boolean isLinkValueUsable() {
            return linkType == null || switch (linkType) {
                case NONE -> true;
                case URL -> linkValue != null && linkValue.startsWith("https://");
                default -> linkValue != null && !linkValue.isBlank();
            };
        }

        Banner.Details toDetails() {
            return new Banner.Details(title.trim(), linkType, linkType == Banner.LinkType.NONE ? null : linkValue, sortOrder,
                    startsAt, endsAt, active);
        }
    }

    record BannerAdminResponse(UUID id, String title, Banner.LinkType linkType, @Nullable String linkValue, int sortOrder,
                               Instant startsAt, Instant endsAt, boolean active, ImageUrls image) {
        static BannerAdminResponse of(Banner b, ImageStore images) {
            Banner.Details d = b.getDetails();
            return new BannerAdminResponse(b.getId(), d.title(), d.linkType(), d.linkValue(), d.sortOrder(), d.startsAt(),
                    d.endsAt(), d.active(), images.urls(b.getImageKey()));
        }
    }
}
