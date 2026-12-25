package com.supermarket.platform.catalogue.domain;

import com.supermarket.platform.common.persistence.AuditedEntity;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** What the shop sells. The sizes it comes in, with their prices, are its {@link ProductVariant}s. */
@Entity
@Table(name = "products")
public class Product extends AuditedEntity {

    /** Customers see only ACTIVE products. */
    public enum Status { DRAFT, ACTIVE, INACTIVE }

    /** From strictest to loosest. Null on a product means that it is not food. */
    public enum FoodType { VEGAN, VEG, EGG, NON_VEG }

    /** @param trackExpiry true when every delivery of this product must carry an expiry date */
    @Embeddable
    public record Details(String name, String description, String hsnCode, BigDecimal gstRate, BigDecimal cessRate,
                          boolean trackExpiry, @Enumerated(EnumType.STRING) FoodType foodType) {
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private String slug;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id")
    private Category category;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_id")
    private Brand brand;
    @Embedded
    private Details details;
    @Enumerated(EnumType.STRING)
    private Status status = Status.DRAFT;
    @OneToMany(mappedBy = "product", cascade = CascadeType.ALL)
    @OrderBy("createdAt, id")
    private List<ProductVariant> variants = new ArrayList<>();
    @OneToMany(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sortOrder, id")
    private List<ProductImage> images = new ArrayList<>();

    protected Product() {
    }

    public Product(String slug, Category category, Brand brand, Details details) {
        this.slug = slug;
        update(category, brand, details);
    }

    public void update(Category category, Brand brand, Details details) {
        this.category = category;
        this.brand = brand;
        this.details = details;
    }

    public Optional<ProductVariant> defaultVariant() {
        return variants.stream().filter(ProductVariant::isDefaultVariant).findFirst();
    }

    public boolean hasActiveVariant() {
        return variants.stream().anyMatch(ProductVariant::isActive);
    }

    public UUID getId() {
        return id;
    }

    public String getSlug() {
        return slug;
    }

    public Category getCategory() {
        return category;
    }

    public Brand getBrand() {
        return brand;
    }

    public Details getDetails() {
        return details;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public List<ProductVariant> getVariants() {
        return variants;
    }

    public List<ProductImage> getImages() {
        return images;
    }
}
