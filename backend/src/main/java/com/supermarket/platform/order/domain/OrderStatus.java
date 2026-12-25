package com.supermarket.platform.order.domain;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * The life of an order. {@link #next} is the only place that says what may follow what. An order that is on its way goes back
 * to READY_FOR_DISPATCH when another delivery partner has to take over.
 */
public enum OrderStatus {
    ORDER_PLACED, ORDER_CONFIRMED, PICKING_IN_PROGRESS, PACKED, READY_FOR_DISPATCH, DELIVERY_ASSIGNED, PICKED_UP,
    OUT_FOR_DELIVERY, ARRIVING_SOON, DELIVERED, DELIVERY_FAILED, RETURNED, CANCELLED;

    private static final Map<OrderStatus, Set<OrderStatus>> NEXT = Map.ofEntries(
            Map.entry(ORDER_PLACED, EnumSet.of(ORDER_CONFIRMED, CANCELLED)),
            Map.entry(ORDER_CONFIRMED, EnumSet.of(PICKING_IN_PROGRESS, CANCELLED)),
            Map.entry(PICKING_IN_PROGRESS, EnumSet.of(PACKED, CANCELLED)),
            Map.entry(PACKED, EnumSet.of(READY_FOR_DISPATCH, CANCELLED)),
            Map.entry(READY_FOR_DISPATCH, EnumSet.of(DELIVERY_ASSIGNED, OUT_FOR_DELIVERY, CANCELLED)),
            Map.entry(DELIVERY_ASSIGNED, EnumSet.of(READY_FOR_DISPATCH, PICKED_UP, CANCELLED)),
            Map.entry(PICKED_UP, EnumSet.of(READY_FOR_DISPATCH, OUT_FOR_DELIVERY)),
            Map.entry(OUT_FOR_DELIVERY, EnumSet.of(READY_FOR_DISPATCH, ARRIVING_SOON, DELIVERED, DELIVERY_FAILED)),
            Map.entry(ARRIVING_SOON, EnumSet.of(READY_FOR_DISPATCH, DELIVERED, DELIVERY_FAILED)),
            Map.entry(DELIVERY_FAILED, EnumSet.of(READY_FOR_DISPATCH, OUT_FOR_DELIVERY, RETURNED)),
            Map.entry(DELIVERED, EnumSet.noneOf(OrderStatus.class)),
            Map.entry(RETURNED, EnumSet.noneOf(OrderStatus.class)),
            Map.entry(CANCELLED, EnumSet.noneOf(OrderStatus.class)));

    public Set<OrderStatus> next() {
        return NEXT.get(this);
    }

    /** The goods are still on the shelf, promised to the order. */
    public boolean isBeforePacking() {
        return ordinal() < PACKED.ordinal();
    }

    /** The goods have left the store, which is when GST rules want an invoice. */
    public boolean hasLeftStore() {
        return ordinal() >= PICKED_UP.ordinal() && this != CANCELLED;
    }

    /** Customers may change their mind until someone starts collecting the products. */
    public boolean isCancellableByCustomer() {
        return this == ORDER_PLACED || this == ORDER_CONFIRMED;
    }
}
