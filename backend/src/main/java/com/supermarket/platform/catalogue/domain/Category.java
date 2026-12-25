package com.supermarket.platform.catalogue.domain;

import com.supermarket.platform.common.persistence.AuditedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

/** A shelf of the shop. Categories nest one level deep: Fruits, then Citrus. */
@Entity
@Table(name = "categories")
public class Category extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private UUID parentId;
    private String name;
    private String slug;
    private String imageKey;
    private int sortOrder;
    private boolean active = true;

    protected Category() {
    }

    public Category(String slug) {
        this.slug = slug;
    }

    public UUID getId() {
        return id;
    }

    public UUID getParentId() {
        return parentId;
    }

    public String getName() {
        return name;
    }

    public String getSlug() {
        return slug;
    }

    public String getImageKey() {
        return imageKey;
    }

    public void setImageKey(String imageKey) {
        this.imageKey = imageKey;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public boolean isActive() {
        return active;
    }

    public void update(String name, UUID parentId, int sortOrder, boolean active) {
        this.name = name;
        this.parentId = parentId;
        this.sortOrder = sortOrder;
        this.active = active;
    }
}
