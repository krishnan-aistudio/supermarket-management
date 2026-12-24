package com.supermarket.platform.catalogue.domain;

import com.supermarket.platform.common.persistence.AuditedEntity;
import jakarta.persistence.Column;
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
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;

/** One size or pack of a product. This is what has a price, a barcode and stock. */
@Entity
@Table(name = "product_variants")
public class ProductVariant extends AuditedEntity {

    public enum Unit { KG, GRAM, LITRE, ML, PACKET, PIECE }

    /**
     * @param unitQuantity how much of {@code unit} the price buys, such as 500 for a 500 gram pack
     * @param soldByWeight loose goods, which may be sold in fractions such as 1.250
     */
    @Embeddable
    public record Details(String name, String sku, String barcode, @Enumerated(EnumType.STRING) Unit unit,
                          BigDecimal unitQuantity, boolean soldByWeight, Integer weightGrams, BigDecimal mrp,
                          BigDecimal sellingPrice, BigDecimal maxPerOrder) {
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", updatable = false)
    private Product product;
    @Embedded
    private Details details;
    @Column(name = "is_default")
    private boolean defaultVariant;
    private boolean active = true;

    protected ProductVariant() {
    }

    public ProductVariant(Product product, Details details, boolean defaultVariant) {
        this.product = product;
        this.details = details;
        this.defaultVariant = defaultVariant;
    }

    /** False when the quantity has a fraction and this is not sold loose. */
    public boolean accepts(BigDecimal quantity) {
        return details.soldByWeight() || quantity.stripTrailingZeros().scale() <= 0;
    }

    public UUID getId() {
        return id;
    }

    public Product getProduct() {
        return product;
    }

    public Details getDetails() {
        return details;
    }

    public void setDetails(Details details) {
        this.details = details;
    }

    public boolean isDefaultVariant() {
        return defaultVariant;
    }

    public void setDefaultVariant(boolean defaultVariant) {
        this.defaultVariant = defaultVariant;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }
}
