package com.supermarket.platform.customer.domain;

import com.supermarket.platform.common.persistence.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

/** Shopping details of a customer, keyed by the user id. */
@Entity
@Table(name = "customer_profiles")
public class CustomerProfile extends AuditedEntity implements Persistable<UUID> {

    public enum DietaryPreference { NONE, VEGETARIAN, EGGETARIAN, VEGAN, JAIN }

    /** What to do when an ordered item turns out to be unavailable. */
    public enum SubstitutionPolicy { ASK, ALLOW, NEVER }

    @Id
    private UUID userId;
    private Short householdSize;
    @Enumerated(EnumType.STRING)
    private DietaryPreference dietaryPreference = DietaryPreference.NONE;
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(columnDefinition = "text[]")
    private List<String> allergies = List.of();
    @Enumerated(EnumType.STRING)
    private SubstitutionPolicy substitutionPolicy = SubstitutionPolicy.ASK;
    private boolean marketingOptIn;
    private String referralCode;
    private int loyaltyPointsBalance;

    protected CustomerProfile() {
    }

    public CustomerProfile(UUID userId, String referralCode) {
        this.userId = userId;
        this.referralCode = referralCode;
    }

    @Override
    public UUID getId() {
        return userId;
    }

    /** The id is assigned, not generated, so Spring Data needs telling that a fresh object is an insert. */
    @Override
    public boolean isNew() {
        return getCreatedAt() == null;
    }

    public Short getHouseholdSize() {
        return householdSize;
    }

    public DietaryPreference getDietaryPreference() {
        return dietaryPreference;
    }

    public List<String> getAllergies() {
        return allergies;
    }

    public SubstitutionPolicy getSubstitutionPolicy() {
        return substitutionPolicy;
    }

    public boolean isMarketingOptIn() {
        return marketingOptIn;
    }

    public String getReferralCode() {
        return referralCode;
    }

    public int getLoyaltyPointsBalance() {
        return loyaltyPointsBalance;
    }

    public void updatePreferences(Short householdSize, DietaryPreference diet, List<String> allergies,
                                  SubstitutionPolicy substitutionPolicy, boolean marketingOptIn) {
        this.householdSize = householdSize;
        this.dietaryPreference = diet;
        this.allergies = List.copyOf(allergies);
        this.substitutionPolicy = substitutionPolicy;
        this.marketingOptIn = marketingOptIn;
    }
}
