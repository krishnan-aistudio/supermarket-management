package com.supermarket.platform.order.application;

import com.supermarket.platform.common.web.CurrentUser;
import com.supermarket.platform.notification.application.NotificationService;
import com.supermarket.platform.notification.application.NotificationService.Category;
import java.util.Map;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Tells customers about the steps of their order that matter to them. */
@Component
class OrderNotices {

    private final NotificationService notifications;

    OrderNotices(NotificationService notifications) {
        this.notifications = notifications;
    }

    @EventListener
    void on(OrderStatusChanged change) {
        String text = switch (change.to()) {
            case ORDER_CONFIRMED -> "The store has accepted your order.";
            case DELIVERY_ASSIGNED -> "A delivery partner is collecting your order.";
            case OUT_FOR_DELIVERY -> "Your order is on its way. Have the delivery code from the app ready.";
            case ARRIVING_SOON -> "Your delivery partner is almost there.";
            case DELIVERED -> "Your order has been delivered. Enjoy!";
            case DELIVERY_FAILED -> "We could not deliver your order. The store will contact you.";
            // Nobody needs to be told what they did themselves.
            case CANCELLED -> CurrentUser.idIfPresent().filter(change.userId()::equals).isPresent() ? null
                    : "Your order was cancelled" + (change.note() == null ? "." : ": " + change.note());
            default -> null;
        };
        if (text != null) {
            notifications.notify(change.userId(), Category.ORDER, "Order " + change.orderNumber(), text,
                    Map.of("orderId", change.orderId().toString(), "status", change.to().name()));
        }
    }
}
