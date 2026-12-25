package com.supermarket.platform.order.application;

import com.supermarket.platform.order.domain.OrderStatus;
import java.util.UUID;

/** Published inside the transaction that changes the order, so listeners commit or roll back with it. */
public record OrderStatusChanged(UUID orderId, UUID userId, String orderNumber, OrderStatus from, OrderStatus to, String note) {
}
