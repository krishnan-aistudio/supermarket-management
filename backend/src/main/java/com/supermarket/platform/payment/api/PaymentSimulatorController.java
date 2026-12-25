package com.supermarket.platform.payment.api;

import com.supermarket.platform.payment.gateway.SimulatedGateway;
import com.supermarket.platform.payment.gateway.SimulatedGateway.Receipt;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Payment simulator")
@RestController
@Profile("!prod")
@ConditionalOnProperty(name = "app.payment.provider", havingValue = "simulator")
class PaymentSimulatorController {

    record SimulatedPaymentRequest(@NotNull Boolean succeed) {
    }

    private final SimulatedGateway gateway;

    PaymentSimulatorController(SimulatedGateway gateway) {
        this.gateway = gateway;
    }

    @Operation(summary = "Pretend to pay", description = "For development only: stands in for the gateway's own payment page. Not there in production.")
    @PostMapping("/api/v1/payments/simulator/{providerOrderId}")
    @PreAuthorize("hasAuthority('shop:use')")
    Receipt pay(@PathVariable String providerOrderId, @Valid @RequestBody SimulatedPaymentRequest request) {
        return gateway.pay(providerOrderId, request.succeed());
    }
}
