package com.supermarket.platform.order.application;

import com.supermarket.platform.cart.application.CartService;
import com.supermarket.platform.cart.application.CartViews.CartLine;
import com.supermarket.platform.cart.application.CartViews.CartView;
import com.supermarket.platform.cart.application.PricedCart;
import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.common.ratelimit.RateLimiter;
import com.supermarket.platform.customer.application.CustomerService;
import com.supermarket.platform.customer.domain.CustomerAddress;
import com.supermarket.platform.delivery.application.SlotService;
import com.supermarket.platform.delivery.domain.DeliveryType;
import com.supermarket.platform.inventory.application.StockService;
import com.supermarket.platform.marketing.application.CouponService;
import com.supermarket.platform.order.domain.CustomerOrder;
import com.supermarket.platform.order.domain.CustomerOrder.PaymentStatus;
import com.supermarket.platform.order.domain.CustomerOrderRepository;
import com.supermarket.platform.order.domain.OrderItem;
import com.supermarket.platform.order.domain.OrderStatus;
import com.supermarket.platform.payment.application.PaymentService;
import com.supermarket.platform.payment.domain.Payment;
import com.supermarket.platform.store.application.StoreService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Turns a cart into an order. */
@Service
public class CheckoutService {

    /**
     * @param slotId        needed for standard delivery, with its date
     * @param expectedTotal what the customer saw. If the order would cost anything else, it is not placed
     */
    public record Request(UUID addressId, DeliveryType deliveryType, UUID slotId, LocalDate deliveryDate,
                          Payment.Method paymentMethod, BigDecimal expectedTotal) {
    }

    private final CustomerOrderRepository orders;
    private final OrderChanges changes;
    private final CartService carts;
    private final CustomerService customers;
    private final StockService stock;
    private final SlotService slots;
    private final CouponService coupons;
    private final PaymentService payments;
    private final StoreService stores;
    private final RateLimiter limiter;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final Duration paymentWindow;

    CheckoutService(CustomerOrderRepository orders, OrderChanges changes, CartService carts, CustomerService customers, StockService stock,
                    SlotService slots, CouponService coupons, PaymentService payments, StoreService stores, RateLimiter limiter,
                    JdbcClient jdbc, Clock clock, @Value("${app.checkout.payment-window}") Duration paymentWindow) {
        this.orders = orders;
        this.changes = changes;
        this.carts = carts;
        this.customers = customers;
        this.stock = stock;
        this.slots = slots;
        this.coupons = coupons;
        this.payments = payments;
        this.stores = stores;
        this.limiter = limiter;
        this.jdbc = jdbc;
        this.clock = clock;
        this.paymentWindow = paymentWindow;
    }

    /**
     * Everything happens in one transaction: either the order exists with its stock, slot, coupon and payment, or nothing
     * changed. The same key always returns the same order.
     */
    @Transactional
    public UUID place(UUID userId, String key, Request request) {
        Optional<CustomerOrder> earlier = orders.findByUserIdAndIdempotencyKey(userId, key);
        if (earlier.isPresent()) {
            return earlier.get().getId();
        }
        // Unpaid orders hold stock for a while, so nobody may place them without end.
        limiter.check("checkout:" + userId, 30, Duration.ofHours(1));
        if (request.paymentMethod().isOnline() && !payments.isOnlinePossible()) {
            throw ApiException.conflict("ONLINE_PAYMENT_OFF", "Online payment is not available. Choose cash on delivery.");
        }
        CustomerAddress address = customers.address(userId, request.addressId());
        PricedCart cart = carts.priceForOrder(userId, address, request.deliveryType());
        // The cart is locked now. If this request waited there for its own twin, the order exists by now.
        earlier = orders.findByUserIdAndIdempotencyKey(userId, key);
        if (earlier.isPresent()) {
            return earlier.get().getId();
        }
        check(cart.view(), request);

        BigDecimal discount = cart.view().discount();
        UUID coupon = discount.signum() > 0 ? cart.coupon().couponId() : null;
        boolean standard = request.deliveryType() == DeliveryType.STANDARD;
        var order = new CustomerOrder("ORD-%06d".formatted(jdbc.sql("select nextval('customer_order_number_seq')").query(Long.class).single()),
                stores.current().getId(), userId, key, request.paymentMethod(), copy(address.getDetails()),
                new CustomerOrder.Delivery(request.deliveryType(), cart.zone().getId(), standard ? request.slotId() : null,
                        standard ? request.deliveryDate() : null, cart.view().delivery().fee(), cart.deliveryGstRate()), coupon);
        for (PricedCart.Line line : cart.lines()) {
            order.addItem(line.variantId(), line.productName(), line.variantName(), line.sku(), line.hsnCode(), line.quantity(), line.mrp(),
                            line.unitPrice(), line.gstRate(), line.cessRate())
                    .setAmounts(line.discount(), line.tax().tax(), line.tax().cess(), line.total());
        }
        order.setTotals(cart.view().itemsTotal(), discount, cart.view().taxTotal());
        boolean free = order.getGrandTotal().signum() == 0;
        if (free) {
            order.setPaymentStatus(PaymentStatus.PAID);
        } else if (request.paymentMethod().isOnline()) {
            order.setPaymentDueAt(clock.instant().plus(paymentWindow));
        }
        orders.saveAndFlush(order);
        changes.recordStatus(order.getId(), null, OrderStatus.ORDER_PLACED, null);

        if (coupon != null) {
            coupons.redeem(coupon, userId, order.getId(), discount);
        }
        if (standard) {
            slots.book(cart.zone().getId(), request.slotId(), request.deliveryDate());
        }
        for (OrderItem item : OrderChanges.inStockOrder(order)) {
            stock.reserve(item.getVariantId(), item.getQuantity(), OrderChanges.reference(order));
        }
        if (!free) {
            payments.create(order.getId(), request.paymentMethod(), order.getGrandTotal());
        }
        carts.clear(userId);
        return order.getId();
    }

    private static void check(CartView cart, Request request) {
        if (cart.items().isEmpty()) {
            throw ApiException.conflict("CART_EMPTY", "Your cart is empty.");
        }
        Optional<CartLine> problem = cart.items().stream().filter(line -> line.problem() != null).findFirst();
        if (problem.isPresent()) {
            throw ApiException.conflict("CART_HAS_PROBLEMS", problem.get().name() + " cannot be ordered like this. Look at your cart again.");
        }
        BigDecimal missing = cart.delivery().shortOfMinimum();
        if (missing.signum() > 0) {
            throw ApiException.conflict("BELOW_MINIMUM_ORDER", "Add products worth ₹" + missing.stripTrailingZeros().toPlainString()
                    + " more. The smallest order is ₹" + cart.delivery().minOrderValue().stripTrailingZeros().toPlainString() + ".");
        }
        if (cart.total().compareTo(request.expectedTotal()) != 0) {
            throw ApiException.conflict("TOTAL_CHANGED", "The total is now ₹" + cart.total().toPlainString()
                    + ", because a price or offer changed. Please check it and order again.");
        }
    }

    private static CustomerOrder.Address copy(CustomerAddress.Details d) {
        return new CustomerOrder.Address(d.recipientName(), d.recipientPhone(), d.line1(), d.line2(), d.landmark(), d.city(), d.state(),
                d.pincode(), d.latitude(), d.longitude(), d.deliveryInstructions());
    }
}
