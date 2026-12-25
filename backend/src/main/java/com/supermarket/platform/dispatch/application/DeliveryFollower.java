package com.supermarket.platform.dispatch.application;

import com.supermarket.platform.dispatch.domain.DeliveryAssignment;
import com.supermarket.platform.dispatch.domain.DeliveryAssignment.Status;
import com.supermarket.platform.dispatch.domain.DeliveryAssignmentRepository;
import com.supermarket.platform.order.application.OrderStatusChanged;
import java.time.Clock;
import java.time.Instant;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Keeps assignments in step with their orders. The partner's app and the store's staff both change the order, and this makes
 * the outcome the same: when an order is delivered, its partner's work and tracking end.
 */
@Component
class DeliveryFollower {

    private final DeliveryAssignmentRepository assignments;
    private final AssignmentService service;
    private final TrackingSignals signals;
    private final Clock clock;

    DeliveryFollower(DeliveryAssignmentRepository assignments, AssignmentService service, TrackingSignals signals, Clock clock) {
        this.assignments = assignments;
        this.service = service;
        this.signals = signals;
        this.clock = clock;
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void on(OrderStatusChanged change) {
        signals.changed(change.orderId());
        assignments.findLive(change.orderId()).ifPresent(live -> follow(live, change));
    }

    private void follow(DeliveryAssignment live, OrderStatusChanged change) {
        Instant now = clock.instant();
        boolean accepted = live.getStatus() == Status.ACCEPTED;
        switch (change.to()) {
            case PICKED_UP, OUT_FOR_DELIVERY, ARRIVING_SOON -> {
                if (accepted) {
                    live.pickedUp(now);
                } else {
                    live.end(Status.CANCELLED, now, "The store sent it out");
                }
            }
            case DELIVERED -> live.end(accepted ? Status.COMPLETED : Status.CANCELLED, now, null);
            case DELIVERY_FAILED -> live.end(accepted ? Status.FAILED : Status.CANCELLED, now, change.note());
            case CANCELLED -> {
                live.end(Status.CANCELLED, now, "Order cancelled");
                if (accepted) {
                    service.tellPartner(live, "Order " + change.orderNumber() + " was cancelled", "You no longer need to deliver it.");
                }
            }
            case READY_FOR_DISPATCH -> live.end(Status.REASSIGNED, now, null);
            default -> { }
        }
    }
}
