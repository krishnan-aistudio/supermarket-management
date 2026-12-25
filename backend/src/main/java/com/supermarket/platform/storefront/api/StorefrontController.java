package com.supermarket.platform.storefront.api;

import com.supermarket.platform.catalogue.domain.Product.FoodType;
import com.supermarket.platform.common.web.CurrentUser;
import com.supermarket.platform.common.web.PageResponse;
import com.supermarket.platform.storefront.application.ProductSort;
import com.supermarket.platform.storefront.application.StorefrontService;
import com.supermarket.platform.storefront.application.StorefrontViews.BrandView;
import com.supermarket.platform.storefront.application.StorefrontViews.CategoryView;
import com.supermarket.platform.storefront.application.StorefrontViews.HomeView;
import com.supermarket.platform.storefront.application.StorefrontViews.PersonalHomeView;
import com.supermarket.platform.storefront.application.StorefrontViews.ProductCard;
import com.supermarket.platform.storefront.application.StorefrontViews.ProductDetail;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.function.Function;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Browsing needs no account. Only the personal part of the home page does. */
@Tag(name = "Shop")
@RestController
@RequestMapping("/api/v1")
@SecurityRequirements
class StorefrontController {

    private final StorefrontService shop;

    StorefrontController(StorefrontService shop) {
        this.shop = shop;
    }

    @Operation(summary = "The home page", description = "Banners, categories, today's offers and best sellers.")
    @GetMapping("/home")
    HomeView home() {
        return shop.home();
    }

    @Operation(summary = "My part of the home page", description = "Recently bought, often bought and recommended products.")
    @SecurityRequirement(name = "bearer")
    @GetMapping("/home/personal")
    @PreAuthorize("hasAuthority('shop:use')")
    PersonalHomeView personalHome() {
        return shop.personalHome(CurrentUser.get().id());
    }

    @Operation(summary = "Categories, with their sub-categories")
    @GetMapping("/categories")
    List<CategoryView> categories() {
        return shop.categories();
    }

    @Operation(summary = "Brands on sale", description = "Give a category's slug to list only its brands.")
    @GetMapping("/brands")
    List<BrandView> brands(@RequestParam(required = false) String category) {
        return shop.brands(category);
    }

    @Operation(summary = "Search and browse products", description = """
            `q` matches names, brands and categories and forgives small spelling mistakes. It also finds a whole barcode or SKU. \
            Categories and brands are given by slug.""")
    @GetMapping("/products")
    PageResponse<ProductCard> products(
            @RequestParam(required = false) @Size(max = 100) String q,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) @Size(max = 50) List<String> brand,
            @RequestParam(required = false) @DecimalMin("0") BigDecimal minPrice,
            @RequestParam(required = false) @DecimalMin("0") BigDecimal maxPrice,
            @RequestParam(defaultValue = "false") boolean inStock,
            @RequestParam(defaultValue = "false") boolean onOffer,
            @RequestParam(required = false) List<FoodType> foodType,
            @RequestParam(defaultValue = "RELEVANCE") ProductSort sort,
            @RequestParam(defaultValue = "0") @Min(0) @Max(10_000) int page,
            @RequestParam(defaultValue = "24") @Min(1) @Max(100) int size) {
        return PageResponse.of(shop.search(new StorefrontService.Search(q, category, brand, minPrice, maxPrice, inStock, onOffer,
                foodType, sort), PageRequest.of(page, size)), Function.identity());
    }

    @Operation(summary = "One product", description = "Takes its id or its slug.")
    @GetMapping("/products/{idOrSlug}")
    ProductDetail product(@PathVariable String idOrSlug) {
        return shop.product(idOrSlug);
    }

    @Operation(summary = "Similar products")
    @GetMapping("/products/{idOrSlug}/similar")
    List<ProductCard> similar(@PathVariable String idOrSlug) {
        return shop.similar(idOrSlug);
    }
}
