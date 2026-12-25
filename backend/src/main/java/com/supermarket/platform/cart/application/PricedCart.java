package com.supermarket.platform.cart.application;

import com.supermarket.platform.cart.application.CartViews.CartView;
import com.supermarket.platform.cart.application.Pricing.Tax;
import com.supermarket.platform.delivery.domain.DeliveryZone;
import com.supermarket.platform.marketing.application.CouponService.Offer;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** A cart with everything an order needs to copy. */
public record PricedCart(UUID cartId, List<Line> lines, Offer coupon, DeliveryZone zone, BigDecimal deliveryGstRate, CartView view) {

    /** @param total after the line's share of the discount */
    public record Line(UUID variantId, String productName, String variantName, String sku, String hsnCode, BigDecimal quantity,
                       BigDecimal mrp, BigDecimal unitPrice, BigDecimal discount, BigDecimal gstRate, BigDecimal cessRate, Tax tax,
                       BigDecimal total) {
    }
}
