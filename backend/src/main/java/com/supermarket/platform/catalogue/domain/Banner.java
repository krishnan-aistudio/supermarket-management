package com.supermarket.platform.catalogue.domain;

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
import java.time.Instant;
import java.util.UUID;

/** A promotional picture on the home page, shown between two moments. */
@Entity
@Table(name = "banners")
public class Banner extends AuditedEntity {

    /** What tapping the banner opens. OFFER is for the offers of a later phase. */
    public enum LinkType { NONE, CATEGORY, PRODUCT, OFFER, URL }

    /** @param linkValue the slug of the category or product, or the address */
    @Embeddable
    public record Details(String title, @Enumerated(EnumType.STRING) LinkType linkType, String linkValue, int sortOrder,
                          Instant startsAt, Instant endsAt, boolean active) {
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private String imageKey;
    @Embedded
    private Details details;

    protected Banner() {
    }

    public Banner(String imageKey, Details details) {
        this.imageKey = imageKey;
        this.details = details;
    }

    public UUID getId() {
        return id;
    }

    public String getImageKey() {
        return imageKey;
    }

    public void setImageKey(String imageKey) {
        this.imageKey = imageKey;
    }

    public Details getDetails() {
        return details;
    }

    public void setDetails(Details details) {
        this.details = details;
    }
}
