package com.supermarket.platform.cart.application;

import com.supermarket.platform.catalogue.domain.Product.FoodType;
import com.supermarket.platform.delivery.application.SlotService.DaySlots;
import com.supermarket.platform.delivery.domain.DeliveryType;
import com.supermarket.platform.media.ImageStore.ImageUrls;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** What customers see of their cart and of the choices at checkout. */
public final class CartViews {

    private CartViews() {
    }

    public enum LineProblem { UNAVAILABLE, OUT_OF_STOCK, NOT_ENOUGH_STOCK, OVER_LIMIT }

    @Schema(description = "One size of a product in the cart. A line with a problem is not in the totals, and blocks checkout.")
    public record CartLine(UUID variantId, String slug, String name, String variantName, @Nullable ImageUrls image,
                           @Nullable FoodType foodType, boolean soldByWeight, BigDecimal quantity, BigDecimal availableStock,
                           @Nullable BigDecimal maxPerOrder, BigDecimal mrp, BigDecimal unitPrice, BigDecimal lineTotal,
                           @Nullable LineProblem problem) {
    }

    public record CouponView(String code, @Nullable String description, BigDecimal discount,
                             @Schema(description = "Why it takes nothing off right now") @Nullable String problem) {
    }

    @Schema(description = "GST already inside the total, for one rate")
    public record TaxView(BigDecimal rate, BigDecimal taxable, BigDecimal tax, BigDecimal cess) {
    }

    @Schema(description = "What delivery to the chosen address costs")
    public record DeliveryView(DeliveryType type, BigDecimal fee, BigDecimal minOrderValue,
                               @Schema(description = "Goods still needed to reach the minimum order") BigDecimal shortOfMinimum,
                               @Schema(description = "Goods still needed for free delivery") @Nullable BigDecimal shortOfFree) {
    }

    @Schema(description = "`delivery` is there once an address is given that we deliver to. Until then `total` has no delivery fee.")
    public record CartView(List<CartLine> items, BigDecimal mrpTotal, BigDecimal itemsTotal, @Nullable CouponView coupon,
                           BigDecimal discount, @Nullable DeliveryView delivery, List<TaxView> taxes, BigDecimal taxTotal,
                           BigDecimal total, boolean canCheckout) {
    }

    @Schema(description = "`delivers` is false when the address is outside every delivery zone. The rest is then empty.")
    public record CheckoutOptions(boolean delivers, @Nullable BigDecimal standardFee, @Nullable BigDecimal freeDeliveryThreshold,
                                  @Nullable BigDecimal minOrderValue, @Nullable BigDecimal expressFee, List<DaySlots> slots,
                                  @Schema(description = "False when the shop takes cash only") boolean onlinePayment) {
    }
}
