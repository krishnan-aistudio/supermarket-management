package com.supermarket.platform.payment.application;

import java.util.UUID;

/** Announced in the transaction that records it. {@code full} when nothing the customer paid is left with the store. */
public record RefundCompleted(UUID orderId, boolean full) {
}
