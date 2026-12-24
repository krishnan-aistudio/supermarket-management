package com.supermarket.platform.inventory.domain;

import com.supermarket.platform.common.persistence.AuditedEntity;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "suppliers")
public class Supplier extends AuditedEntity {

    @Embeddable
    public record Details(String name, String gstin, String contactName, String phone, String email, String address) {
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Embedded
    private Details details;
    private boolean active = true;

    protected Supplier() {
    }

    public Supplier(Details details) {
        this.details = details;
    }

    public void update(Details details, boolean active) {
        this.details = details;
        this.active = active;
    }

    public UUID getId() {
        return id;
    }

    public Details getDetails() {
        return details;
    }

    public boolean isActive() {
        return active;
    }
}
