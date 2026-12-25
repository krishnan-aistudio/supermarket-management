package com.supermarket.platform.store.domain;

import com.supermarket.platform.common.persistence.AuditedEntity;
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

/** A supermarket branch. The platform runs one today; tables already carry its id so that a second can follow. */
@Entity
@Table(name = "stores")
public class Store extends AuditedEntity {

    @Embeddable
    public record Details(
            String name, String gstin, String fssaiNumber, String phone, String addressLine1, String addressLine2, String city,
            @JdbcTypeCode(SqlTypes.CHAR) String stateCode, @JdbcTypeCode(SqlTypes.CHAR) String pincode,
            BigDecimal latitude, BigDecimal longitude) {
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private String code;
    @Embedded
    private Details details;
    private boolean active = true;

    protected Store() {
    }

    public Store(String code, Details details) {
        this.code = code;
        this.details = details;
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
}
