package com.supermarket.platform.cart.api;

import com.supermarket.platform.cart.application.CartService;
import com.supermarket.platform.cart.application.CartViews.CartView;
import com.supermarket.platform.cart.application.CartViews.CheckoutOptions;
import com.supermarket.platform.common.web.CurrentUser;
import com.supermarket.platform.delivery.domain.DeliveryType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Cart and checkout")
@RestController
@RequestMapping("/api/v1")
@PreAuthorize("hasAuthority('shop:use')")
class CartController {

    record QuantityRequest(@NotNull @DecimalMin("0") @Digits(integer = 6, fraction = 3) BigDecimal quantity) {
    }

    record CouponCodeRequest(@NotBlank @Size(max = 30) String code) {
    }

    private final CartService carts;

    CartController(CartService carts) {
        this.carts = carts;
    }

    @Operation(summary = "My cart, at today's prices", description = "Give the address to include the delivery fee.")
    @GetMapping("/cart")
    CartView cart(@RequestParam(required = false) UUID addressId, @RequestParam(defaultValue = "STANDARD") DeliveryType deliveryType) {
        return carts.view(CurrentUser.get().id(), addressId, deliveryType);
    }

    @Operation(summary = "Set how many of a product size are in my cart", description = "0 takes it out.")
    @PutMapping("/cart/items/{variantId}")
    CartView setQuantity(@PathVariable UUID variantId, @Valid @RequestBody QuantityRequest request) {
        carts.setQuantity(CurrentUser.get().id(), variantId, request.quantity());
        return current();
    }

    @Operation(summary = "Empty my cart")
    @DeleteMapping("/cart")
    CartView clear() {
        carts.clear(CurrentUser.get().id());
        return current();
    }

    @PostMapping("/cart/coupon")
    CartView applyCoupon(@Valid @RequestBody CouponCodeRequest request) {
        carts.applyCoupon(CurrentUser.get().id(), request.code());
        return current();
    }

    @DeleteMapping("/cart/coupon")
    CartView removeCoupon() {
        carts.removeCoupon(CurrentUser.get().id());
        return current();
    }

    @Operation(summary = "How an address can be delivered to and paid for", description = "Fees, free delivery slots and payment methods.")
    @GetMapping("/checkout/options")
    CheckoutOptions options(@RequestParam UUID addressId) {
        return carts.options(CurrentUser.get().id(), addressId);
    }

    private CartView current() {
        return carts.view(CurrentUser.get().id(), null, DeliveryType.STANDARD);
    }
}
