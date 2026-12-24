package com.supermarket.platform.catalogue.application;

import com.supermarket.platform.audit.application.AuditService;
import com.supermarket.platform.catalogue.domain.Brand;
import com.supermarket.platform.catalogue.domain.BrandRepository;
import com.supermarket.platform.catalogue.domain.Category;
import com.supermarket.platform.catalogue.domain.CategoryRepository;
import com.supermarket.platform.catalogue.domain.Product;
import com.supermarket.platform.catalogue.domain.ProductImage;
import com.supermarket.platform.catalogue.domain.ProductRepository;
import com.supermarket.platform.catalogue.domain.ProductVariant;
import com.supermarket.platform.catalogue.domain.ProductVariantRepository;
import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.media.ImageStore;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import org.hibernate.Hibernate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Products, the sizes they come in, and their pictures. Every method returns products with all their parts loaded. */
@Service
public class ProductService {

    static final int MAX_IMAGES = 8;
    private static final int IMAGE_EDGE = 1000;

    public record Filter(UUID categoryId, UUID brandId, Product.Status status, String search) {
    }

    private final ProductRepository products;
    private final ProductVariantRepository variants;
    private final CategoryRepository categories;
    private final BrandRepository brands;
    private final ImageStore images;
    private final AuditService audit;

    ProductService(ProductRepository products, ProductVariantRepository variants, CategoryRepository categories,
                   BrandRepository brands, ImageStore images, AuditService audit) {
        this.products = products;
        this.variants = variants;
        this.categories = categories;
        this.brands = brands;
        this.images = images;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public Page<Product> search(Filter filter, Pageable pageable) {
        String text = filter.search() == null || filter.search().isBlank() ? null : filter.search().trim();
        String pattern = text == null ? null : "%" + text.toLowerCase(Locale.ROOT).replaceAll("([\\\\%_])", "\\\\$1") + "%";
        Page<Product> page = products.search(filter.categoryId(), filter.brandId(), filter.status(), pattern, text, pageable);
        page.forEach(ProductService::load);
        return page;
    }

    @Transactional(readOnly = true)
    public Product get(UUID id) {
        return load(find(id));
    }

    @Transactional(readOnly = true)
    public Product getByBarcode(String barcode) {
        return load(variants.findWithProductByDetailsBarcode(barcode)
                .orElseThrow(() -> ApiException.notFound("No product has this barcode.")).getProduct());
    }

    /** The first variant is the default one. */
    @Transactional
    public Product create(UUID categoryId, UUID brandId, Product.Details details, List<ProductVariant.Details> sizes) {
        Product product = products.save(new Product(Slugs.unique(details.name(), products::existsBySlug),
                category(categoryId), brand(brandId), details));
        for (ProductVariant.Details size : sizes) {
            checkCodesAreFree(size, null);
            product.getVariants().add(variants.saveAndFlush(new ProductVariant(product, size, product.getVariants().isEmpty())));
        }
        audit.success("PRODUCT_CREATED", "PRODUCT", product.getId(), Map.of("name", details.name()));
        return load(product);
    }

    @Transactional
    public Product update(UUID id, UUID categoryId, UUID brandId, Product.Details details) {
        Product product = find(id);
        product.update(category(categoryId), brand(brandId), details);
        audit.success("PRODUCT_UPDATED", "PRODUCT", id, Map.of("name", details.name()));
        return load(product);
    }

    @Transactional
    public Product setStatus(UUID id, Product.Status status) {
        Product product = find(id);
        if (status == Product.Status.ACTIVE && !product.hasActiveVariant()) {
            throw ApiException.conflict("NO_ACTIVE_VARIANT", "Activate at least one size first.");
        }
        product.setStatus(status);
        audit.success("PRODUCT_STATUS_CHANGED", "PRODUCT", id, Map.of("status", status.name()));
        return load(product);
    }

    /** Only for products that were never stocked or sold. The foreign keys say whether that is so. */
    @Transactional
    public void delete(UUID id) {
        Product product = load(find(id));
        String name = product.getDetails().name();
        List<String> keys = product.getImages().stream().map(ProductImage::getObjectKey).toList();
        products.delete(product);
        try {
            products.flush();
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("PRODUCT_IN_USE", "This product has stock or sales history. Deactivate it instead.");
        }
        keys.forEach(images::delete);
        audit.success("PRODUCT_DELETED", "PRODUCT", id, Map.of("name", name));
    }

    @Transactional
    public Product addVariant(UUID productId, ProductVariant.Details details, boolean makeDefault) {
        Product product = find(productId);
        checkCodesAreFree(details, null);
        boolean isDefault = makeDefault || product.getVariants().isEmpty();
        if (isDefault) {
            clearDefault(product);
        }
        product.getVariants().add(variants.save(new ProductVariant(product, details, isDefault)));
        audit.success("VARIANT_CREATED", "PRODUCT", productId, Map.of("sku", details.sku()));
        return load(product);
    }

    @Transactional
    public Product updateVariant(UUID variantId, ProductVariant.Details details, boolean makeDefault) {
        ProductVariant variant = variant(variantId);
        checkCodesAreFree(details, variant);
        ProductVariant.Details before = variant.getDetails();
        if (makeDefault && !variant.isDefaultVariant()) {
            if (!variant.isActive()) {
                throw ApiException.conflict("VARIANT_INACTIVE", "Activate this size before making it the default.");
            }
            clearDefault(variant.getProduct());
            variant.setDefaultVariant(true);
        }
        variant.setDetails(details);
        audit.success("VARIANT_UPDATED", "PRODUCT", variant.getProduct().getId(), Map.of("sku", details.sku()));
        if (before.sellingPrice().compareTo(details.sellingPrice()) != 0 || before.mrp().compareTo(details.mrp()) != 0) {
            audit.success("PRICE_CHANGED", "PRODUCT", variant.getProduct().getId(), Map.of("sku", details.sku(),
                    "oldPrice", before.sellingPrice(), "newPrice", details.sellingPrice(),
                    "oldMrp", before.mrp(), "newMrp", details.mrp()));
        }
        return load(variant.getProduct());
    }

    /** When the default size goes, the next active one takes over. A product on sale must keep at least one. */
    @Transactional
    public Product setVariantActive(UUID variantId, boolean active) {
        ProductVariant variant = variant(variantId);
        Product product = variant.getProduct();
        variant.setActive(active);
        if (!product.hasActiveVariant() && product.getStatus() == Product.Status.ACTIVE) {
            throw ApiException.conflict("NO_ACTIVE_VARIANT", "This is the only active size. Deactivate the product instead.");
        }
        boolean defaultIsActive = product.defaultVariant().map(ProductVariant::isActive).orElse(false);
        if (!defaultIsActive && product.hasActiveVariant()) {
            clearDefault(product);
            product.getVariants().stream().filter(ProductVariant::isActive).findFirst()
                    .ifPresent(next -> next.setDefaultVariant(true));
        }
        audit.success(active ? "VARIANT_ACTIVATED" : "VARIANT_DEACTIVATED", "PRODUCT", product.getId(),
                Map.of("sku", variant.getDetails().sku()));
        return load(product);
    }

    @Transactional
    public Product addImage(UUID productId, UUID variantId, String altText, byte[] upload) {
        Product product = find(productId);
        if (product.getImages().size() >= MAX_IMAGES) {
            throw ApiException.conflict("IMAGE_LIMIT", "A product can have up to " + MAX_IMAGES + " pictures.");
        }
        if (variantId != null && product.getVariants().stream().noneMatch(v -> v.getId().equals(variantId))) {
            throw ApiException.badRequest("UNKNOWN_VARIANT", "This size does not belong to the product.");
        }
        int last = product.getImages().stream().mapToInt(ProductImage::getSortOrder).max().orElse(-1);
        String alt = altText == null || altText.isBlank() ? product.getDetails().name() : altText.trim();
        product.getImages().add(new ProductImage(product, variantId, images.save("products", upload, IMAGE_EDGE), alt, last + 1));
        products.flush();
        return load(product);
    }

    /** {@code imageIds} must name every picture of the product once. The first becomes the main one. */
    @Transactional
    public Product orderImages(UUID productId, List<UUID> imageIds) {
        Product product = find(productId);
        Map<UUID, ProductImage> byId = product.getImages().stream().collect(Collectors.toMap(ProductImage::getId, i -> i));
        if (imageIds.size() != byId.size() || !byId.keySet().equals(new java.util.HashSet<>(imageIds))) {
            throw ApiException.badRequest("IMAGE_MISMATCH", "List every picture of this product once.");
        }
        for (int i = 0; i < imageIds.size(); i++) {
            byId.get(imageIds.get(i)).setSortOrder(i);
        }
        product.getImages().sort(Comparator.comparingInt(ProductImage::getSortOrder));
        return load(product);
    }

    @Transactional
    public Product deleteImage(UUID productId, UUID imageId) {
        Product product = find(productId);
        ProductImage image = product.getImages().stream().filter(i -> i.getId().equals(imageId)).findFirst()
                .orElseThrow(() -> ApiException.notFound("Picture not found."));
        product.getImages().remove(image);
        images.delete(image.getObjectKey());
        return load(product);
    }

    private Product find(UUID id) {
        return products.findById(id).orElseThrow(() -> ApiException.notFound("Product not found."));
    }

    private ProductVariant variant(UUID id) {
        return variants.findWithProductById(id).orElseThrow(() -> ApiException.notFound("Size not found."));
    }

    private Category category(UUID id) {
        return categories.findById(id)
                .orElseThrow(() -> ApiException.badRequest("UNKNOWN_CATEGORY", "This category does not exist."));
    }

    private Brand brand(UUID id) {
        return id == null ? null : brands.findById(id)
                .orElseThrow(() -> ApiException.badRequest("UNKNOWN_BRAND", "This brand does not exist."));
    }

    /** The database allows one default at any moment, so the old one has to be written before the new one. */
    private void clearDefault(Product product) {
        product.defaultVariant().ifPresent(old -> {
            old.setDefaultVariant(false);
            variants.flush();
        });
    }

    private void checkCodesAreFree(ProductVariant.Details details, ProductVariant current) {
        ProductVariant.Details own = current == null ? null : current.getDetails();
        if ((own == null || !own.sku().equals(details.sku())) && variants.existsByDetailsSku(details.sku())) {
            throw ApiException.conflict("SKU_IN_USE", "Another product already uses SKU " + details.sku() + ".");
        }
        if (details.barcode() != null && (own == null || !Objects.equals(own.barcode(), details.barcode()))
                && variants.existsByDetailsBarcode(details.barcode())) {
            throw ApiException.conflict("BARCODE_IN_USE", "Another product already uses barcode " + details.barcode() + ".");
        }
    }

    private static Product load(Product product) {
        Hibernate.initialize(product.getCategory());
        Hibernate.initialize(product.getBrand());
        Hibernate.initialize(product.getVariants());
        Hibernate.initialize(product.getImages());
        return product;
    }
}
