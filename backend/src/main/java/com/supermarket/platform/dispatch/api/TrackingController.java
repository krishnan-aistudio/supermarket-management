package com.supermarket.platform.dispatch.api;

import com.supermarket.platform.common.web.CurrentUser;
import com.supermarket.platform.dispatch.application.DispatchViews.TrackingView;
import com.supermarket.platform.dispatch.application.TrackingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Orders")
@RestController
@RequestMapping("/api/v1/delivery")
class TrackingController {

    private final TrackingService tracking;

    TrackingController(TrackingService tracking) {
        this.tracking = tracking;
    }

    @Operation(summary = "Follow a delivery", description = "For the customer who ordered, and for staff who manage deliveries. To hear about each change, open a WebSocket at /api/v1/live/tracking and send {\"token\": \"<access token>\", \"orderId\": \"<id>\"}. It answers with this same object, now and after every change.")
    @GetMapping("/{orderId}/tracking")
    @PreAuthorize("hasAnyAuthority('shop:use', 'delivery:manage')")
    TrackingView trackDelivery(@PathVariable UUID orderId) {
        CurrentUser user = CurrentUser.get();
        return tracking.follow(user.id(), user.authorities().contains(TrackingSocket.MANAGE), orderId);
    }
}
