package com.supermarket.platform.order.application;

import com.supermarket.platform.cart.application.CartService;
import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.order.domain.CustomerOrder;
import com.supermarket.platform.order.domain.CustomerOrderRepository;
import com.supermarket.platform.order.domain.OrderItem;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What customers do with an order they have placed. */
@Service
public class CustomerOrderService {

    private final CustomerOrderRepository orders;
    private final OrderChanges changes;
    private final CartService carts;

    CustomerOrderService(CustomerOrderRepository orders, OrderChanges changes, CartService carts) {
        this.orders = orders;
        this.changes = changes;
        this.carts = carts;
    }

    @Transactional
    public void cancel(UUID userId, UUID orderId, String reason) {
        CustomerOrder order = changes.lock(orderId);
        if (!order.getUserId().equals(userId)) {
            throw ApiException.notFound("Order not found.");
        }
        if (!order.getStatus().isCancellableByCustomer()) {
            throw ApiException.conflict("TOO_LATE_TO_CANCEL", "This order is " + OrderChanges.words(order.getStatus())
                    + " and can no longer be cancelled here. Please call the store.");
        }
        changes.cancel(order, reason);
    }

    /** Puts the same products in the cart, as many as there are. Returns the names of those that are not to be had. */
    @Transactional
    public List<String> reorder(UUID userId, UUID orderId) {
        CustomerOrder order = orders.findByIdAndUserId(orderId, userId).orElseThrow(() -> ApiException.notFound("Order not found."));
        Map<UUID, BigDecimal> wanted = order.getItems().stream().collect(Collectors.toMap(OrderItem::getVariantId, OrderItem::getQuantity));
        return carts.addAll(userId, wanted);
    }
}
