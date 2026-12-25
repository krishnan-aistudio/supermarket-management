package com.supermarket.platform.customer.domain;

import com.supermarket.platform.common.persistence.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "customer_addresses")
public class CustomerAddress extends AuditedEntity {

    /** Everything the customer can edit. */
    @Embeddable
    public record Details(
            String label, String recipientName, String recipientPhone, String line1, String line2, String landmark,
            String city, String state, @JdbcTypeCode(SqlTypes.CHAR) String pincode,
            BigDecimal latitude, BigDecimal longitude, String deliveryInstructions) {
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(updatable = false)
    private UUID userId;
    @Embedded
    private Details details;
    @Column(name = "is_default")
    private boolean defaultAddress;

    protected CustomerAddress() {
    }

    public CustomerAddress(UUID userId, Details details, boolean defaultAddress) {
        this.userId = userId;
        this.details = details;
        this.defaultAddress = defaultAddress;
    }

    public UUID getId() {
        return id;
    }

    public Details getDetails() {
        return details;
    }

    public void setDetails(Details details) {
        this.details = details;
    }

    public boolean isDefaultAddress() {
        return defaultAddress;
    }

    public void makeDefault() {
        this.defaultAddress = true;
    }
}
