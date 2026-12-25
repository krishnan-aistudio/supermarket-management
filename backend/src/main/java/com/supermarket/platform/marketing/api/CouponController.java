package com.supermarket.platform.marketing.api;

import com.supermarket.platform.common.web.PageResponse;
import com.supermarket.platform.marketing.application.CouponService;
import com.supermarket.platform.marketing.domain.Coupon;
import com.supermarket.platform.marketing.domain.Coupon.DiscountType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Admin: coupons")
@RestController
@RequestMapping("/api/v1/admin/coupons")
@PreAuthorize("hasAuthority('marketing:manage')")
class CouponController {

    record CouponRequest(
            @Size(max = 300) String description,
            @NotNull DiscountType discountType,
            @Schema(description = "Percent or rupees, depending on the type")
            @NotNull @Positive @Digits(integer = 10, fraction = 2) BigDecimal discountValue,
            @Schema(description = "The most it can take off. Mostly for percentages.")
            @Positive @Digits(integer = 10, fraction = 2) BigDecimal maxDiscount,
            @NotNull @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal minPurchaseValue,
            boolean firstOrderOnly,
            @Schema(description = "How often it can be used in all. Leave out for no limit.") @Min(1) Integer usageLimit,
            @NotNull @Min(1) @Max(1000) Integer perCustomerLimit,
            @NotNull Instant startsAt,
            @NotNull Instant endsAt,
            @NotNull Boolean active) {

        @AssertTrue(message = "endsAt must be after startsAt")
        @Schema(hidden = true)
        boolean isPeriodValid() {
            return startsAt == null || endsAt == null || endsAt.isAfter(startsAt);
        }

        Coupon.Details toDetails() {
            return new Coupon.Details(description, discountType, discountValue, maxDiscount, minPurchaseValue, firstOrderOnly,
                    usageLimit, perCustomerLimit, startsAt, endsAt, active);
        }
    }

    record NewCouponRequest(
            @NotNull @Pattern(regexp = "[A-Za-z0-9]{3,30}", message = "must be 3 to 30 letters and digits")
            @Schema(example = "WELCOME50") String code,
            @NotNull @Valid CouponRequest coupon) {
    }

    record CouponResponse(UUID id, String code, @Nullable String description, DiscountType discountType, BigDecimal discountValue,
                          @Nullable BigDecimal maxDiscount, BigDecimal minPurchaseValue, boolean firstOrderOnly,
                          @Nullable Integer usageLimit, int usedCount, int perCustomerLimit, Instant startsAt, Instant endsAt,
                          boolean active) {
        static CouponResponse of(Coupon coupon) {
            Coupon.Details d = coupon.getDetails();
            return new CouponResponse(coupon.getId(), coupon.getCode(), d.description(), d.discountType(), d.discountValue(),
                    d.maxDiscount(), d.minPurchaseValue(), d.firstOrderOnly(), d.usageLimit(), coupon.getUsedCount(),
                    d.perCustomerLimit(), d.startsAt(), d.endsAt(), d.active());
        }
    }

    private final CouponService coupons;

    CouponController(CouponService coupons) {
        this.coupons = coupons;
    }

    @Operation(summary = "List coupons", description = "Newest first.")
    @GetMapping
    PageResponse<CouponResponse> list(@RequestParam(defaultValue = "0") @Min(0) int page,
                                      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return PageResponse.of(coupons.all(PageRequest.of(page, size, Sort.by("createdAt").descending().and(Sort.by("id")))),
                CouponResponse::of);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    CouponResponse create(@Valid @RequestBody NewCouponRequest request) {
        return CouponResponse.of(coupons.create(request.code(), request.coupon().toDetails()));
    }

    @Operation(summary = "Change a coupon", description = "Its code cannot change.")
    @PutMapping("/{id}")
    CouponResponse update(@PathVariable UUID id, @Valid @RequestBody CouponRequest request) {
        return CouponResponse.of(coupons.update(id, request.toDetails()));
    }
}
