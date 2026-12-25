package com.supermarket.platform.dispatch.application;

import com.supermarket.platform.common.geo.GeoPoint;
import java.math.BigDecimal;
import java.math.RoundingMode;
import org.jspecify.annotations.Nullable;

/** Estimates made from straight lines, so that they cost nothing and work without a maps account. */
final class Travel {

    /** Finding the counter, checking the bags. */
    static final int PICKUP_MINUTES = 5;
    /** What one more delivery on the same trip adds. */
    static final int MINUTES_PER_DELIVERY = 12;
    /** Streets are longer than the straight line. */
    private static final double ROAD_FACTOR = 1.3;

    private Travel() {
    }

    static @Nullable Double roadKm(@Nullable GeoPoint from, @Nullable GeoPoint to) {
        return from == null || to == null ? null : from.kmTo(to) * ROAD_FACTOR;
    }

    static @Nullable BigDecimal rounded(@Nullable Double km) {
        return km == null ? null : BigDecimal.valueOf(km).setScale(2, RoundingMode.HALF_UP);
    }
}
