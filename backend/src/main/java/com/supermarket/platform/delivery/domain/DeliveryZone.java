package com.supermarket.platform.delivery.domain;

import com.supermarket.platform.common.persistence.AuditedEntity;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** An area the store delivers to, with its prices. */
@Entity
@Table(name = "delivery_zones")
public class DeliveryZone extends AuditedEntity {

    /**
     * @param radiusKm              distance from the store. Together with PIN codes, an address must satisfy both
     * @param freeDeliveryThreshold standard delivery is free from this order value. Null means never
     */
    @Embeddable
    public record Details(String name, BigDecimal radiusKm, BigDecimal minOrderValue, BigDecimal standardFee,
                          BigDecimal freeDeliveryThreshold, boolean expressEnabled, BigDecimal expressFee, boolean active) {
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(updatable = false)
    private UUID storeId;
    @Embedded
    private Details details;
    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "delivery_zone_pincodes", joinColumns = @JoinColumn(name = "zone_id"))
    @Column(name = "pincode")
    @JdbcTypeCode(SqlTypes.CHAR)
    private Set<String> pincodes = new TreeSet<>();

    protected DeliveryZone() {
    }

    public DeliveryZone(UUID storeId, Details details, Collection<String> pincodes) {
        this.storeId = storeId;
        update(details, pincodes);
    }

    public void update(Details details, Collection<String> pincodes) {
        this.details = details;
        this.pincodes.retainAll(pincodes);
        this.pincodes.addAll(pincodes);
    }

    /**
     * Whether this zone reaches an address.
     *
     * @param distanceKm from the store, or null when the address has no place on the map
     */
    public boolean covers(String pincode, Double distanceKm) {
        if (!pincodes.isEmpty() && !pincodes.contains(pincode)) {
            return false;
        }
        // A listed PIN code is enough for an address without a position. A radius alone needs one.
        return details.radiusKm() == null ? !pincodes.isEmpty()
                : distanceKm == null ? !pincodes.isEmpty() : distanceKm <= details.radiusKm().doubleValue();
    }

    public UUID getId() {
        return id;
    }

    public Details getDetails() {
        return details;
    }

    public Set<String> getPincodes() {
        return pincodes;
    }
}
