package com.supermarket.platform.cart.application;

import com.supermarket.platform.cart.application.CartViews.CartLine;
import com.supermarket.platform.cart.application.CartViews.CartView;
import com.supermarket.platform.cart.application.CartViews.CheckoutOptions;
import com.supermarket.platform.cart.application.CartViews.CouponView;
import com.supermarket.platform.cart.application.CartViews.DeliveryView;
import com.supermarket.platform.cart.application.CartViews.LineProblem;
import com.supermarket.platform.cart.application.CartViews.TaxView;
import com.supermarket.platform.cart.application.Pricing.Tax;
import com.supermarket.platform.catalogue.domain.Product.FoodType;
import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.common.ratelimit.RateLimiter;
import com.supermarket.platform.customer.application.CustomerService;
import com.supermarket.platform.customer.domain.CustomerAddress;
import com.supermarket.platform.delivery.application.SlotService;
import com.supermarket.platform.delivery.application.ZoneService;
import com.supermarket.platform.delivery.domain.DeliveryType;
import com.supermarket.platform.delivery.domain.DeliveryZone;
import com.supermarket.platform.marketing.application.CouponService;
import com.supermarket.platform.marketing.application.CouponService.Offer;
import com.supermarket.platform.media.ImageStore;
import com.supermarket.platform.payment.application.PaymentService;
import com.supermarket.platform.store.application.StoreService;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Each customer's cart. It stores only what was chosen: prices, stock and offers are read again every time, so a cart left
 * for a week shows today's prices.
 */
@Service
public class CartService {

    private static final int MAX_LINES = 100;

    private record Row(UUID variantId, String slug, String name, String variantName, String sku, String hsnCode, String image,
                       FoodType foodType, boolean soldByWeight, BigDecimal quantity, BigDecimal available, BigDecimal maxPerOrder,
                       BigDecimal mrp, BigDecimal price, BigDecimal gstRate, BigDecimal cessRate, boolean onSale) {

        LineProblem problem() {
            if (!onSale) {
                return LineProblem.UNAVAILABLE;
            }
            if (available.signum() <= 0) {
                return LineProblem.OUT_OF_STOCK;
            }
            if (quantity.compareTo(available) > 0) {
                return LineProblem.NOT_ENOUGH_STOCK;
            }
            return maxPerOrder != null && quantity.compareTo(maxPerOrder) > 0 ? LineProblem.OVER_LIMIT : null;
        }
    }

    private static final String ROWS = """
            select v.id as variant_id, p.slug, p.name, v.name as variant_name, v.sku, p.hsn_code,
                   (select object_key from product_images i where i.product_id = p.id
                    order by i.variant_id is not distinct from v.id desc, i.sort_order, i.id limit 1) as image,
                   p.food_type, v.sold_by_weight, %s as quantity,
                   greatest(coalesce(s.on_hand_quantity - s.reserved_quantity, 0), 0) as available, v.max_per_order,
                   v.mrp, v.selling_price as price, p.gst_rate, p.cess_rate,
                   (v.active and p.status = 'ACTIVE' and c.active and (pc.id is null or pc.active)) as on_sale
            from product_variants v
            join products p on p.id = v.product_id
            join categories c on c.id = p.category_id
            left join categories pc on pc.id = c.parent_id
            left join inventory s on s.variant_id = v.id
            """;

    private final JdbcClient jdbc;
    private final StoreService stores;
    private final CouponService coupons;
    private final CustomerService customers;
    private final ZoneService zones;
    private final SlotService slots;
    private final PaymentService payments;
    private final ImageStore images;
    private final RateLimiter limiter;
    private final BigDecimal deliveryGstRate;

    CartService(JdbcClient jdbc, StoreService stores, CouponService coupons, CustomerService customers, ZoneService zones,
                SlotService slots, PaymentService payments, ImageStore images, RateLimiter limiter,
                @Value("${app.checkout.delivery-gst-rate}") BigDecimal deliveryGstRate) {
        this.jdbc = jdbc;
        this.stores = stores;
        this.coupons = coupons;
        this.customers = customers;
        this.zones = zones;
        this.slots = slots;
        this.payments = payments;
        this.images = images;
        this.limiter = limiter;
        this.deliveryGstRate = deliveryGstRate;
    }

    /** @param addressId where it should go, once chosen. The delivery fee depends on it */
    @Transactional
    public CartView view(UUID userId, @Nullable UUID addressId, DeliveryType type) {
        DeliveryZone zone = addressId == null ? null : zoneOf(customers.address(userId, addressId));
        return price(userId, zone, type, false).view();
    }

    @Transactional(readOnly = true)
    public CheckoutOptions options(UUID userId, UUID addressId) {
        DeliveryZone zone = zoneOf(customers.address(userId, addressId));
        if (zone == null) {
            return new CheckoutOptions(false, null, null, null, null, List.of(), payments.isOnlinePossible());
        }
        DeliveryZone.Details d = zone.getDetails();
        return new CheckoutOptions(true, d.standardFee(), d.freeDeliveryThreshold(), d.minOrderValue(),
                d.expressEnabled() ? d.expressFee() : null, slots.upcoming(zone.getId()), payments.isOnlinePossible());
    }

    /** Puts exactly this many in the cart. None takes the product out. */
    @Transactional
    public void setQuantity(UUID userId, UUID variantId, BigDecimal quantity) {
        UUID cart = lockCart(userId);
        if (quantity.signum() == 0) {
            jdbc.sql("delete from cart_items where cart_id = :cart and variant_id = :variant")
                    .param("cart", cart).param("variant", variantId).update();
            return;
        }
        Row row = jdbc.sql(ROWS.formatted("cast(:quantity as numeric)") + " where v.id = :variant")
                .param("quantity", quantity).param("variant", variantId).query(Row.class).optional()
                .orElseThrow(() -> ApiException.notFound("This product is not available."));
        if (!row.soldByWeight() && quantity.stripTrailingZeros().scale() > 0) {
            throw ApiException.badRequest("WHOLE_NUMBER_REQUIRED", row.name() + " is sold in whole units.");
        }
        if (row.problem() != null) {
            throw refusal(row);
        }
        int lines = jdbc.sql("select count(*) from cart_items where cart_id = :cart and variant_id <> :variant")
                .param("cart", cart).param("variant", variantId).query(Integer.class).single();
        if (lines >= MAX_LINES) {
            throw ApiException.conflict("CART_FULL", "A cart can hold " + MAX_LINES + " different products.");
        }
        put(cart, variantId, quantity);
    }

    /** Adds as much as there is of each. Returns the names of products that could not be added at all. */
    @Transactional
    public List<String> addAll(UUID userId, Map<UUID, BigDecimal> wanted) {
        UUID cart = lockCart(userId);
        List<String> missing = new ArrayList<>();
        Map<UUID, BigDecimal> already = new TreeMap<>();
        rows(cart).forEach(row -> already.put(row.variantId(), row.quantity()));
        wanted.forEach((variantId, quantity) -> {
            Row row = jdbc.sql(ROWS.formatted("cast(:quantity as numeric)") + " where v.id = :variant")
                    .param("quantity", quantity.max(already.getOrDefault(variantId, BigDecimal.ZERO)))
                    .param("variant", variantId).query(Row.class).single();
            BigDecimal possible = row.quantity().min(row.available());
            if (row.maxPerOrder() != null) {
                possible = possible.min(row.maxPerOrder());
            }
            boolean room = already.containsKey(variantId) || already.size() < MAX_LINES;
            if (!row.onSale() || possible.signum() <= 0 || !room) {
                missing.add(row.name());
            } else {
                put(cart, variantId, possible);
                already.put(variantId, possible);
            }
        });
        return missing;
    }

    @Transactional
    public void applyCoupon(UUID userId, String code) {
        // Otherwise a program could try codes until one works.
        limiter.check("coupon:" + userId, 30, Duration.ofHours(1));
        UUID cart = lockCart(userId);
        UUID coupon = coupons.byCode(code).getId();
        Offer offer = coupons.evaluate(coupon, userId, price(userId, null, DeliveryType.STANDARD, false).view().itemsTotal());
        if (offer.problem() != null) {
            throw ApiException.conflict("COUPON_NOT_USABLE", offer.problem());
        }
        jdbc.sql("update shopping_carts set coupon_id = :coupon, updated_at = now() where id = :cart")
                .param("coupon", coupon).param("cart", cart).update();
    }

    @Transactional
    public void removeCoupon(UUID userId) {
        jdbc.sql("update shopping_carts set coupon_id = null, updated_at = now() where id = :cart").param("cart", lockCart(userId)).update();
    }

    @Transactional
    public void clear(UUID userId) {
        UUID cart = lockCart(userId);
        jdbc.sql("delete from cart_items where cart_id = :cart").param("cart", cart).update();
        removeCoupon(userId);
    }

    /**
     * Prices the cart for an order. Until the caller's transaction ends, nobody can change the cart, order from it again or use
     * up its coupon.
     */
    @Transactional
    public PricedCart priceForOrder(UUID userId, CustomerAddress address, DeliveryType type) {
        lockCart(userId);
        DeliveryZone zone = zoneOf(address);
        if (zone == null) {
            throw ApiException.conflict("NOT_DELIVERABLE", "We do not deliver to this address yet.");
        }
        return price(userId, zone, type, true);
    }

    private PricedCart price(UUID userId, @Nullable DeliveryZone zone, DeliveryType type, boolean lockCoupon) {
        UUID cart = cart(userId);
        List<Row> rows = rows(cart);
        List<Row> good = rows.stream().filter(row -> row.problem() == null).toList();
        List<BigDecimal> gross = good.stream().map(row -> Pricing.times(row.price(), row.quantity())).toList();
        BigDecimal itemsTotal = sum(gross);
        BigDecimal mrpTotal = sum(good.stream().map(row -> Pricing.times(row.mrp(), row.quantity())).toList());

        UUID couponId = jdbc.sql("select coupon_id from shopping_carts where id = :cart").param("cart", cart)
                .query((rs, n) -> new UUID[] {rs.getObject(1, UUID.class)}).single()[0];
        Offer offer = couponId == null ? null
                : lockCoupon ? coupons.lockAndEvaluate(couponId, userId, itemsTotal) : coupons.evaluate(couponId, userId, itemsTotal);
        BigDecimal discount = offer == null ? Pricing.ZERO : offer.discount();
        List<BigDecimal> shares = Pricing.share(discount, gross);

        List<PricedCart.Line> lines = new ArrayList<>();
        Map<BigDecimal, Tax> taxes = new TreeMap<>();
        for (int i = 0; i < good.size(); i++) {
            Row row = good.get(i);
            BigDecimal total = gross.get(i).subtract(shares.get(i));
            Tax tax = Pricing.taxInside(total, row.gstRate(), row.cessRate());
            taxes.merge(row.gstRate(), tax, CartService::add);
            lines.add(new PricedCart.Line(row.variantId(), row.name(), row.variantName(), row.sku(), row.hsnCode(), row.quantity(),
                    row.mrp(), row.price(), shares.get(i), row.gstRate(), row.cessRate(), tax, total));
        }

        DeliveryView delivery = zone == null ? null : delivery(zone.getDetails(), type, itemsTotal);
        BigDecimal fee = delivery == null ? Pricing.ZERO : delivery.fee();
        if (fee.signum() > 0) {
            taxes.merge(deliveryGstRate.setScale(2), Pricing.taxInside(fee, deliveryGstRate, BigDecimal.ZERO), CartService::add);
        }
        BigDecimal taxTotal = sum(taxes.values().stream().map(tax -> tax.tax().add(tax.cess())).toList());
        boolean ready = !rows.isEmpty() && good.size() == rows.size() && (delivery == null || delivery.shortOfMinimum().signum() == 0);

        var view = new CartView(rows.stream().map(this::line).toList(), mrpTotal, itemsTotal,
                offer == null ? null : new CouponView(offer.code(), offer.description(), offer.discount(), offer.problem()),
                discount, delivery,
                taxes.entrySet().stream().map(e -> new TaxView(e.getKey(), e.getValue().taxable(), e.getValue().tax(), e.getValue().cess())).toList(),
                taxTotal, itemsTotal.subtract(discount).add(fee), ready);
        return new PricedCart(cart, lines, offer, zone, deliveryGstRate, view);
    }

    private static DeliveryView delivery(DeliveryZone.Details zone, DeliveryType type, BigDecimal itemsTotal) {
        BigDecimal free = zone.freeDeliveryThreshold();
        // Both limits look at the goods before any coupon, so that a coupon never makes delivery dearer.
        boolean isFree = free != null && itemsTotal.compareTo(free) >= 0;
        BigDecimal minimum = zone.minOrderValue().subtract(itemsTotal).max(Pricing.ZERO);
        if (type == DeliveryType.EXPRESS) {
            if (!zone.expressEnabled()) {
                throw ApiException.conflict("EXPRESS_UNAVAILABLE", "There is no express delivery to this address.");
            }
            return new DeliveryView(type, zone.expressFee(), zone.minOrderValue(), minimum, null);
        }
        return new DeliveryView(type, isFree ? Pricing.ZERO : zone.standardFee(), zone.minOrderValue(), minimum,
                free == null || isFree || zone.standardFee().signum() == 0 ? null : free.subtract(itemsTotal));
    }

    private CartLine line(Row row) {
        LineProblem problem = row.problem();
        return new CartLine(row.variantId(), row.slug(), row.name(), row.variantName(), images.urls(row.image()), row.foodType(),
                row.soldByWeight(), row.quantity(), row.available(), row.maxPerOrder(), row.mrp(), row.price(),
                Pricing.times(row.price(), row.quantity()), problem);
    }

    private static ApiException refusal(Row row) {
        return switch (row.problem()) {
            case UNAVAILABLE -> ApiException.conflict("NOT_ON_SALE", row.name() + " is not sold at the moment.");
            case OUT_OF_STOCK -> ApiException.conflict("INSUFFICIENT_STOCK", row.name() + " is out of stock.");
            case NOT_ENOUGH_STOCK -> ApiException.conflict("INSUFFICIENT_STOCK", "Only " + plain(row.available()) + " left.");
            case OVER_LIMIT -> ApiException.conflict("ORDER_LIMIT", "You can order up to " + plain(row.maxPerOrder()) + " of this.");
        };
    }

    private DeliveryZone zoneOf(CustomerAddress address) {
        CustomerAddress.Details d = address.getDetails();
        return zones.zoneFor(d.pincode(), d.latitude(), d.longitude()).orElse(null);
    }

    private List<Row> rows(UUID cart) {
        return jdbc.sql(ROWS.formatted("ci.quantity") + " join cart_items ci on ci.variant_id = v.id where ci.cart_id = :cart order by ci.created_at, ci.id")
                .param("cart", cart).query(Row.class).list();
    }

    private void put(UUID cart, UUID variantId, BigDecimal quantity) {
        jdbc.sql("""
                insert into cart_items (cart_id, variant_id, quantity) values (:cart, :variant, :quantity)
                on conflict (cart_id, variant_id) do update set quantity = excluded.quantity, updated_at = now()""")
                .param("cart", cart).param("variant", variantId).param("quantity", quantity).update();
    }

    private UUID cart(UUID userId) {
        UUID store = stores.current().getId();
        return find(userId, store, "").orElseGet(() -> {
            jdbc.sql("insert into shopping_carts (user_id, store_id) values (:user, :store) on conflict do nothing")
                    .param("user", userId).param("store", store).update();
            return find(userId, store, "").orElseThrow();
        });
    }

    /** Two requests for one cart, such as a double tap on "Place order", go through one after the other. */
    private UUID lockCart(UUID userId) {
        cart(userId);
        return find(userId, stores.current().getId(), " for update").orElseThrow();
    }

    private Optional<UUID> find(UUID userId, UUID store, String lock) {
        return jdbc.sql("select id from shopping_carts where user_id = :user and store_id = :store" + lock)
                .param("user", userId).param("store", store).query(UUID.class).optional();
    }

    private static Tax add(Tax a, Tax b) {
        return new Tax(a.taxable().add(b.taxable()), a.tax().add(b.tax()), a.cess().add(b.cess()));
    }

    private static BigDecimal sum(List<BigDecimal> amounts) {
        return amounts.stream().reduce(Pricing.ZERO, BigDecimal::add);
    }

    private static String plain(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }
}
