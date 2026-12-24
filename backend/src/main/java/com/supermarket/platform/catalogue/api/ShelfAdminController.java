package com.supermarket.platform.catalogue.api;

import com.supermarket.platform.catalogue.api.CatalogueDtos.BannerAdminResponse;
import com.supermarket.platform.catalogue.api.CatalogueDtos.BannerRequest;
import com.supermarket.platform.catalogue.api.CatalogueDtos.BrandAdminResponse;
import com.supermarket.platform.catalogue.api.CatalogueDtos.BrandRequest;
import com.supermarket.platform.catalogue.api.CatalogueDtos.CategoryAdminResponse;
import com.supermarket.platform.catalogue.api.CatalogueDtos.CategoryRequest;
import com.supermarket.platform.catalogue.application.BannerService;
import com.supermarket.platform.catalogue.application.BrandService;
import com.supermarket.platform.catalogue.application.CategoryService;
import com.supermarket.platform.media.ImageStore;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** The frame around the products: categories, brands and the home page's banners. */
@Tag(name = "Admin: categories, brands and banners")
@RestController
@RequestMapping("/api/v1/admin")
class ShelfAdminController {

    private static final String CATALOGUE = "hasAuthority('catalogue:manage')";
    private static final String MARKETING = "hasAuthority('marketing:manage')";

    private final CategoryService categories;
    private final BrandService brands;
    private final BannerService banners;
    private final ImageStore images;

    ShelfAdminController(CategoryService categories, BrandService brands, BannerService banners, ImageStore images) {
        this.categories = categories;
        this.brands = brands;
        this.banners = banners;
        this.images = images;
    }

    @GetMapping("/categories")
    @PreAuthorize(CATALOGUE)
    List<CategoryAdminResponse> categories() {
        return categories.all().stream().map(c -> CategoryAdminResponse.of(c, images)).toList();
    }

    @PostMapping("/categories")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(CATALOGUE)
    CategoryAdminResponse createCategory(@Valid @RequestBody CategoryRequest request) {
        return CategoryAdminResponse.of(categories.create(request.name().trim(), request.parentId(), request.sortOrder()), images);
    }

    @Operation(summary = "Change a category", description = "An inactive category and its products are hidden from customers.")
    @PutMapping("/categories/{id}")
    @PreAuthorize(CATALOGUE)
    CategoryAdminResponse updateCategory(@PathVariable UUID id, @Valid @RequestBody CategoryRequest request) {
        return CategoryAdminResponse.of(categories.update(id, request.name().trim(), request.parentId(), request.sortOrder(),
                !Boolean.FALSE.equals(request.active())), images);
    }

    @PutMapping(path = "/categories/{id}/image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(CATALOGUE)
    CategoryAdminResponse setCategoryImage(@PathVariable UUID id, @RequestPart MultipartFile file) throws IOException {
        return CategoryAdminResponse.of(categories.setImage(id, file.getBytes()), images);
    }

    @GetMapping("/brands")
    @PreAuthorize(CATALOGUE)
    List<BrandAdminResponse> brands() {
        return brands.all().stream().map(b -> BrandAdminResponse.of(b, images)).toList();
    }

    @PostMapping("/brands")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(CATALOGUE)
    BrandAdminResponse createBrand(@Valid @RequestBody BrandRequest request) {
        return BrandAdminResponse.of(brands.create(request.name().trim()), images);
    }

    @PutMapping("/brands/{id}")
    @PreAuthorize(CATALOGUE)
    BrandAdminResponse updateBrand(@PathVariable UUID id, @Valid @RequestBody BrandRequest request) {
        return BrandAdminResponse.of(brands.update(id, request.name().trim(), !Boolean.FALSE.equals(request.active())), images);
    }

    @PutMapping(path = "/brands/{id}/logo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(CATALOGUE)
    BrandAdminResponse setBrandLogo(@PathVariable UUID id, @RequestPart MultipartFile file) throws IOException {
        return BrandAdminResponse.of(brands.setLogo(id, file.getBytes()), images);
    }

    @GetMapping("/banners")
    @PreAuthorize(MARKETING)
    List<BannerAdminResponse> banners() {
        return banners.all().stream().map(b -> BannerAdminResponse.of(b, images)).toList();
    }

    @Operation(summary = "Add a home page banner", description = "Send the details as a JSON part called `banner` and the picture as `file`.")
    @PostMapping(path = "/banners", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(MARKETING)
    BannerAdminResponse createBanner(@Valid @RequestPart BannerRequest banner, @RequestPart MultipartFile file) throws IOException {
        return BannerAdminResponse.of(banners.create(banner.toDetails(), file.getBytes()), images);
    }

    @PutMapping("/banners/{id}")
    @PreAuthorize(MARKETING)
    BannerAdminResponse updateBanner(@PathVariable UUID id, @Valid @RequestBody BannerRequest request) {
        return BannerAdminResponse.of(banners.update(id, request.toDetails()), images);
    }

    @PutMapping(path = "/banners/{id}/image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(MARKETING)
    BannerAdminResponse setBannerImage(@PathVariable UUID id, @RequestPart MultipartFile file) throws IOException {
        return BannerAdminResponse.of(banners.setImage(id, file.getBytes()), images);
    }

    @DeleteMapping("/banners/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(MARKETING)
    void deleteBanner(@PathVariable UUID id) {
        banners.delete(id);
    }
}
