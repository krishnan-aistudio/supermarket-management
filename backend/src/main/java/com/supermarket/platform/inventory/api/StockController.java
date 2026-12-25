package com.supermarket.platform.inventory.api;

import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.common.web.PageResponse;
import com.supermarket.platform.inventory.application.StockQueries;
import com.supermarket.platform.inventory.application.StockQueries.BatchLevel;
import com.supermarket.platform.inventory.application.StockQueries.Movement;
import com.supermarket.platform.inventory.application.StockQueries.StockLevel;
import com.supermarket.platform.inventory.application.StockService;
import com.supermarket.platform.inventory.application.StockService.Receipt;
import com.supermarket.platform.inventory.domain.StockMovement.Type;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Admin: stock")
@RestController
@RequestMapping("/api/v1/admin/inventory")
class StockController {

    private static final String VIEW = "hasAuthority('inventory:view')";
    private static final String MANAGE = "hasAuthority('inventory:manage')";

    record StockInRequest(
            @NotNull @Positive @Digits(integer = 9, fraction = 3) BigDecimal quantity,
            @Size(max = 60) @Pattern(regexp = ".*\\S.*", message = "must not be blank") String batchNumber,
            LocalDate manufacturedOn,
            @Schema(description = "Required, with a batch number, for products that track expiry") LocalDate expiresOn,
            @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal unitCost,
            @Size(max = 255) String reason) {
    }

    enum StockOutType { STOCK_OUT, DAMAGED, EXPIRED }

    record StockOutRequest(
            @NotNull @Positive @Digits(integer = 9, fraction = 3) BigDecimal quantity,
            @NotNull StockOutType type,
            @Schema(description = "Leave out to take whatever expires first") UUID batchId,
            @NotBlank @Size(max = 255) String reason) {
    }

    record StockCountRequest(
            @NotNull @DecimalMin("0") @Digits(integer = 9, fraction = 3) BigDecimal countedQuantity,
            @NotBlank @Size(max = 255) String reason) {
    }

    record ReorderLevelRequest(@NotNull @DecimalMin("0") @Digits(integer = 9, fraction = 3) BigDecimal reorderLevel) {
    }

    private final StockService stock;
    private final StockQueries queries;

    StockController(StockService stock, StockQueries queries) {
        this.stock = stock;
        this.queries = queries;
    }

    @Operation(summary = "Stock levels", description = "`lowStock=true` lists only what needs reordering, emptiest first.")
    @GetMapping
    @PreAuthorize(VIEW)
    PageResponse<StockLevel> levels(@RequestParam(required = false) String search,
                                    @RequestParam(defaultValue = "false") boolean lowStock,
                                    @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        return PageResponse.of(queries.levels(search, lowStock, pageable), Function.identity());
    }

    @Operation(summary = "Batches that expire soon or already have")
    @GetMapping("/expiring")
    @PreAuthorize(VIEW)
    List<BatchLevel> expiring(@RequestParam(defaultValue = "7") @Min(0) @Max(365) int days) {
        return queries.expiringWithin(days);
    }

    @GetMapping("/{variantId}")
    @PreAuthorize(VIEW)
    StockLevel level(@PathVariable UUID variantId) {
        return queries.level(variantId).orElseThrow(() -> ApiException.notFound("Product size not found."));
    }

    @GetMapping("/{variantId}/batches")
    @PreAuthorize(VIEW)
    List<BatchLevel> batches(@PathVariable UUID variantId) {
        return queries.batches(variantId);
    }

    @Operation(summary = "Movement history", description = "Newest first. This record can never be edited.")
    @GetMapping("/{variantId}/movements")
    @PreAuthorize(VIEW)
    PageResponse<Movement> movements(@PathVariable UUID variantId, @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        return PageResponse.of(queries.movements(variantId, pageable), Function.identity());
    }

    @Operation(summary = "Add stock without a purchase order")
    @PostMapping("/{variantId}/stock-in")
    @PreAuthorize(MANAGE)
    StockLevel stockIn(@PathVariable UUID variantId, @Valid @RequestBody StockInRequest request) {
        stock.receive(variantId, new Receipt(request.quantity(), request.batchNumber(), request.manufacturedOn(), request.expiresOn(),
                request.unitCost(), null), Type.STOCK_IN, null, request.reason());
        return level(variantId);
    }

    @Operation(summary = "Take stock out, such as damaged goods")
    @PostMapping("/{variantId}/stock-out")
    @PreAuthorize(MANAGE)
    StockLevel stockOut(@PathVariable UUID variantId, @Valid @RequestBody StockOutRequest request) {
        stock.remove(variantId, request.quantity(), request.batchId(), Type.valueOf(request.type().name()), null, request.reason());
        return level(variantId);
    }

    @Operation(summary = "Set stock to a counted quantity")
    @PostMapping("/{variantId}/count")
    @PreAuthorize(MANAGE)
    StockLevel count(@PathVariable UUID variantId, @Valid @RequestBody StockCountRequest request) {
        stock.recordCount(variantId, request.countedQuantity(), request.reason());
        return level(variantId);
    }

    @Operation(summary = "Set when to warn about low stock")
    @PutMapping("/{variantId}/reorder-level")
    @PreAuthorize(MANAGE)
    StockLevel setReorderLevel(@PathVariable UUID variantId, @Valid @RequestBody ReorderLevelRequest request) {
        stock.setReorderLevel(variantId, request.reorderLevel());
        return level(variantId);
    }
}
