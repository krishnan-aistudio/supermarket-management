package com.supermarket.platform.order.api;

import com.supermarket.platform.order.application.OrderPaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Payment webhooks")
@RestController
@SecurityRequirements
class PaymentWebhookController {

    private final OrderPaymentService payments;

    PaymentWebhookController(OrderPaymentService payments) {
        this.payments = payments;
    }

    /** The body is taken as bytes, because the signature covers exactly those. */
    @Operation(summary = "News from Razorpay", description = "Needs no login. Anything without a valid signature is refused.")
    @PostMapping("/api/v1/payments/webhook")
    ResponseEntity<Void> receive(@RequestHeader("X-Razorpay-Event-Id") String eventId, @RequestHeader("X-Razorpay-Signature") String signature,
                                 @RequestBody byte[] body) {
        return ResponseEntity.status(payments.receiveWebhook(eventId, body, signature) ? 200 : 401).build();
    }
}
