package com.supermarket.platform.dispatch.domain;

import com.supermarket.platform.common.persistence.AuditedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

/** How a store hands out its deliveries, and what partners earn. */
@Entity
@Table(name = "dispatch_settings")
public class DispatchSettings extends AuditedEntity {

    @Id
    private UUID storeId;
    private boolean automatic = true;
    private int offerSeconds = 60;
    private BigDecimal baseEarning;
    private BigDecimal earningPerKm;

    protected DispatchSettings() {
    }

    public DispatchSettings(UUID storeId) {
        this.storeId = storeId;
    }

    public void update(boolean automatic, int offerSeconds, BigDecimal baseEarning, BigDecimal earningPerKm) {
        this.automatic = automatic;
        this.offerSeconds = offerSeconds;
        this.baseEarning = baseEarning;
        this.earningPerKm = earningPerKm;
    }

    public boolean hasEarnings() {
        return baseEarning != null || earningPerKm != null;
    }

    /** Null when partners are paid in another way. */
    public BigDecimal earningFor(BigDecimal distanceKm) {
        if (!hasEarnings()) {
            return null;
        }
        BigDecimal base = baseEarning == null ? BigDecimal.ZERO : baseEarning;
        BigDecimal road = earningPerKm == null || distanceKm == null ? BigDecimal.ZERO : earningPerKm.multiply(distanceKm);
        return base.add(road).setScale(2, RoundingMode.HALF_UP);
    }

    public boolean isAutomatic() {
        return automatic;
    }

    public int getOfferSeconds() {
        return offerSeconds;
    }

    public BigDecimal getBaseEarning() {
        return baseEarning;
    }

    public BigDecimal getEarningPerKm() {
        return earningPerKm;
    }
}
