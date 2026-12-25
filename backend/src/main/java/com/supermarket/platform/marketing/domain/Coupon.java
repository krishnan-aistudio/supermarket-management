package com.supermarket.platform.marketing.domain;

import com.supermarket.platform.common.persistence.AuditedEntity;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "coupons")
public class Coupon extends AuditedEntity {

    public enum DiscountType { PERCENTAGE, FLAT }

    /** @param usageLimit how often it can be used in all. Null means no limit */
    @Embeddable
    public record Details(String description, @Enumerated(EnumType.STRING) DiscountType discountType, BigDecimal discountValue,
                          BigDecimal maxDiscount, BigDecimal minPurchaseValue, boolean firstOrderOnly, Integer usageLimit,
                          int perCustomerLimit, Instant startsAt, Instant endsAt, boolean active) {
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private String code;
    @Embedded
    private Details details;
    private int usedCount;

    protected Coupon() {
    }

    public Coupon(String code, Details details) {
        this.code = code;
        this.details = details;
    }

    /** What it takes off goods worth {@code itemsTotal}. Never more than they cost. */
    public BigDecimal discountOn(BigDecimal itemsTotal) {
        BigDecimal discount = details.discountType() == DiscountType.FLAT ? details.discountValue()
                : itemsTotal.multiply(details.discountValue()).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        if (details.maxDiscount() != null) {
            discount = discount.min(details.maxDiscount());
        }
        return discount.min(itemsTotal);
    }

    public boolean isUsedUp() {
        return details.usageLimit() != null && usedCount >= details.usageLimit();
    }

    public void countUse() {
        usedCount++;
    }

    public void uncountUse() {
        usedCount--;
    }

    public UUID getId() {
        return id;
    }

    public String getCode() {
        return code;
    }

    public Details getDetails() {
        return details;
    }

    public void setDetails(Details details) {
        this.details = details;
    }

    public int getUsedCount() {
        return usedCount;
    }
}
