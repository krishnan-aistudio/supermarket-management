package com.supermarket.platform.marketing.application;

import com.supermarket.platform.audit.application.AuditService;
import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.marketing.domain.Coupon;
import com.supermarket.platform.marketing.domain.Coupon.DiscountType;
import com.supermarket.platform.marketing.domain.CouponRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Coupon codes: what they are worth, who may use them, and how often they were used. */
@Service
public class CouponService {

    /** @param problem why it takes nothing off right now, in words for the customer. Null when it works */
    public record Offer(UUID couponId, String code, String description, BigDecimal discount, String problem) {
    }

    private final CouponRepository coupons;
    private final JdbcClient jdbc;
    private final AuditService audit;
    private final Clock clock;

    CouponService(CouponRepository coupons, JdbcClient jdbc, AuditService audit, Clock clock) {
        this.coupons = coupons;
        this.jdbc = jdbc;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Coupon byCode(String code) {
        return coupons.findByCode(normalize(code))
                .orElseThrow(() -> ApiException.badRequest("COUPON_UNKNOWN", "We do not know this coupon code."));
    }

    /** Works out what the coupon does for this customer and basket. */
    @Transactional(readOnly = true)
    public Offer evaluate(UUID couponId, UUID userId, BigDecimal itemsTotal) {
        return evaluate(coupons.findById(couponId).orElseThrow(), userId, itemsTotal);
    }

    /** Like {@link #evaluate}, and stops others from using up the coupon until the caller's transaction ends. */
    @Transactional
    public Offer lockAndEvaluate(UUID couponId, UUID userId, BigDecimal itemsTotal) {
        return evaluate(coupons.lock(couponId).orElseThrow(), userId, itemsTotal);
    }

    /** Records that an order used it. Call {@link #lockAndEvaluate} first, in the same transaction. */
    @Transactional
    public void redeem(UUID couponId, UUID userId, UUID orderId, BigDecimal discount) {
        coupons.lock(couponId).orElseThrow().countUse();
        jdbc.sql("insert into coupon_redemptions (coupon_id, user_id, order_id, discount) values (:coupon, :user, :order, :discount)")
                .param("coupon", couponId).param("user", userId).param("order", orderId).param("discount", discount).update();
    }

    /** Lets the customer use the coupon again after the order was cancelled. */
    @Transactional
    public void giveBack(UUID couponId, UUID orderId) {
        Coupon coupon = coupons.lock(couponId).orElseThrow();
        if (jdbc.sql("delete from coupon_redemptions where order_id = :order").param("order", orderId).update() > 0) {
            coupon.uncountUse();
        }
    }

    @Transactional(readOnly = true)
    public Page<Coupon> all(Pageable pageable) {
        return coupons.findAll(pageable);
    }

    @Transactional
    public Coupon create(String code, Coupon.Details details) {
        String normal = normalize(code);
        if (coupons.existsByCode(normal)) {
            throw ApiException.conflict("COUPON_CODE_TAKEN", "There is already a coupon called " + normal + ".");
        }
        check(details, 0);
        Coupon coupon = coupons.save(new Coupon(normal, details));
        audit.success("COUPON_CREATED", "COUPON", coupon.getId(), Map.of("code", normal));
        return coupon;
    }

    @Transactional
    public Coupon update(UUID id, Coupon.Details details) {
        Coupon coupon = coupons.lock(id).orElseThrow(() -> ApiException.notFound("Coupon not found."));
        check(details, coupon.getUsedCount());
        coupon.setDetails(details);
        audit.success("COUPON_UPDATED", "COUPON", id, Map.of("code", coupon.getCode(), "active", details.active()));
        return coupon;
    }

    private static void check(Coupon.Details details, int used) {
        if (details.discountType() == DiscountType.PERCENTAGE && details.discountValue().compareTo(BigDecimal.valueOf(100)) > 0) {
            throw ApiException.badRequest("INVALID_DISCOUNT", "A percentage cannot be more than 100.");
        }
        if (details.usageLimit() != null && details.usageLimit() < used) {
            throw ApiException.conflict("LIMIT_BELOW_USE", "It has already been used " + used + " times.");
        }
    }

    private Offer evaluate(Coupon coupon, UUID userId, BigDecimal itemsTotal) {
        String problem = problem(coupon, userId, itemsTotal);
        return new Offer(coupon.getId(), coupon.getCode(), coupon.getDetails().description(),
                problem == null ? coupon.discountOn(itemsTotal) : BigDecimal.ZERO.setScale(2), problem);
    }

    private String problem(Coupon coupon, UUID userId, BigDecimal itemsTotal) {
        Coupon.Details d = coupon.getDetails();
        Instant now = clock.instant();
        if (!d.active() || now.isBefore(d.startsAt()) || !now.isBefore(d.endsAt())) {
            return "This coupon is not running at the moment.";
        }
        if (coupon.isUsedUp()) {
            return "This coupon has been used up.";
        }
        if (itemsTotal.compareTo(d.minPurchaseValue()) < 0) {
            return "Add products worth ₹" + d.minPurchaseValue().subtract(itemsTotal).stripTrailingZeros().toPlainString()
                    + " more to use this coupon.";
        }
        int used = jdbc.sql("select count(*) from coupon_redemptions where coupon_id = :coupon and user_id = :user")
                .param("coupon", coupon.getId()).param("user", userId).query(Integer.class).single();
        if (used >= d.perCustomerLimit()) {
            return "You have already used this coupon.";
        }
        if (d.firstOrderOnly() && jdbc.sql("""
                select exists (select 1 from customer_orders where user_id = :user and status <> 'CANCELLED')""")
                .param("user", userId).query(Boolean.class).single()) {
            return "This coupon is for a first order.";
        }
        return null;
    }

    private static String normalize(String code) {
        return code.trim().toUpperCase(Locale.ROOT);
    }
}
