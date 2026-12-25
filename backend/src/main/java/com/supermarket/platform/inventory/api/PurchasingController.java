package com.supermarket.platform.inventory.api;

import com.supermarket.platform.common.validation.PhoneNumbers;
import com.supermarket.platform.common.web.PageResponse;
import com.supermarket.platform.inventory.application.PurchasingService;
import com.supermarket.platform.inventory.application.PurchasingService.Delivery;
import com.supermarket.platform.inventory.application.PurchasingService.Line;
import com.supermarket.platform.inventory.domain.PurchaseOrder;
import com.supermarket.platform.inventory.domain.PurchaseOrderItem;
import com.supermarket.platform.inventory.domain.Supplier;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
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

@Tag(name = "Admin: suppliers and purchase orders")
@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasAuthority('purchasing:manage')")
class PurchasingController {

    record SupplierRequest(
            @NotBlank @Size(max = 150) String name,
            @Pattern(regexp = "[0-9]{2}[A-Z0-9]{13}", message = "must be a 15-character GSTIN") String gstin,
            @Size(max = 120) String contactName,
            @Size(max = 20) String phone,
            @Email @Size(max = 254) String email,
            @Size(max = 500) String address,
            @Schema(description = "Ignored when creating") Boolean active) {

        Supplier.Details toDetails(PhoneNumbers phones) {
            return new Supplier.Details(name.trim(), gstin, contactName, phone == null ? null : phones.normalize(phone), email, address);
        }
    }

    record SupplierResponse(UUID id, String name, @Nullable String gstin, @Nullable String contactName, @Nullable String phone,
                            @Nullable String email, @Nullable String address, boolean active) {
        static SupplierResponse of(Supplier s) {
            Supplier.Details d = s.getDetails();
            return new SupplierResponse(s.getId(), d.name(), d.gstin(), d.contactName(), d.phone(), d.email(), d.address(), s.isActive());
        }
    }

    record PurchaseLineRequest(
            @NotNull UUID variantId,
            @NotNull @Positive @Digits(integer = 9, fraction = 3) BigDecimal quantity,
            @NotNull @DecimalMin("0") @Digits(integer = 10, fraction = 2) @Schema(description = "Without GST") BigDecimal unitCost,
            @DecimalMin("0") @DecimalMax("100") @Digits(integer = 3, fraction = 2)
            @Schema(description = "Leave out to use the product's rate") BigDecimal gstRate) {
    }

    record PurchaseOrderRequest(
            @NotNull UUID supplierId, LocalDate expectedOn, @Size(max = 500) String notes,
            @NotEmpty @Size(max = 500) List<@Valid @NotNull PurchaseLineRequest> items) {

        List<Line> lines() {
            return items.stream().map(i -> new Line(i.variantId(), i.quantity(), i.unitCost(), i.gstRate())).toList();
        }
    }

    record DeliveryLineRequest(
            @NotNull UUID variantId,
            @NotNull @Positive @Digits(integer = 9, fraction = 3) BigDecimal quantity,
            @Size(max = 60) @Pattern(regexp = ".*\\S.*", message = "must not be blank") String batchNumber,
            LocalDate manufacturedOn, LocalDate expiresOn) {
    }

    record ReceiveRequest(
            @Size(max = 40) @Pattern(regexp = ".*\\S.*", message = "must not be blank") String supplierInvoiceNumber,
            @NotEmpty @Size(max = 500) List<@Valid @NotNull DeliveryLineRequest> items) {
    }

    record PurchaseItemResponse(UUID variantId, String productName, String variantName, String sku, BigDecimal orderedQuantity,
                                BigDecimal receivedQuantity, BigDecimal unitCost, BigDecimal gstRate) {
        static PurchaseItemResponse of(PurchaseOrderItem i) {
            return new PurchaseItemResponse(i.getVariant().getId(), i.getVariant().getProduct().getDetails().name(),
                    i.getVariant().getDetails().name(), i.getVariant().getDetails().sku(), i.getOrderedQuantity(),
                    i.getReceivedQuantity(), i.getUnitCost(), i.getGstRate());
        }
    }

    record PurchaseOrderSummaryResponse(UUID id, String number, UUID supplierId, String supplierName, PurchaseOrder.Status status,
                                        @Nullable String supplierInvoiceNumber, @Nullable LocalDate orderedOn,
                                        @Nullable LocalDate expectedOn, @Nullable Instant receivedAt, BigDecimal subtotal,
                                        BigDecimal taxTotal, BigDecimal grandTotal, @Nullable String notes) {
        static PurchaseOrderSummaryResponse of(PurchaseOrder o) {
            return new PurchaseOrderSummaryResponse(o.getId(), o.getPoNumber(), o.getSupplier().getId(),
                    o.getSupplier().getDetails().name(), o.getStatus(), o.getSupplierInvoiceNumber(), o.getOrderedOn(),
                    o.getExpectedOn(), o.getReceivedAt(), o.getSubtotal(), o.getTaxTotal(), o.getGrandTotal(), o.getNotes());
        }
    }

    record PurchaseOrderResponse(PurchaseOrderSummaryResponse order, List<PurchaseItemResponse> items) {
        static PurchaseOrderResponse of(PurchaseOrder o) {
            return new PurchaseOrderResponse(PurchaseOrderSummaryResponse.of(o),
                    o.getItems().stream().map(PurchaseItemResponse::of).toList());
        }
    }

    private final PurchasingService purchasing;
    private final PhoneNumbers phones;

    PurchasingController(PurchasingService purchasing, PhoneNumbers phones) {
        this.purchasing = purchasing;
        this.phones = phones;
    }

    @GetMapping("/suppliers")
    List<SupplierResponse> suppliers() {
        return purchasing.suppliers().stream().map(SupplierResponse::of).toList();
    }

    @PostMapping("/suppliers")
    @ResponseStatus(HttpStatus.CREATED)
    SupplierResponse createSupplier(@Valid @RequestBody SupplierRequest request) {
        return SupplierResponse.of(purchasing.createSupplier(request.toDetails(phones)));
    }

    @PutMapping("/suppliers/{id}")
    SupplierResponse updateSupplier(@PathVariable UUID id, @Valid @RequestBody SupplierRequest request) {
        return SupplierResponse.of(purchasing.updateSupplier(id, request.toDetails(phones), !Boolean.FALSE.equals(request.active())));
    }

    @Operation(summary = "List purchase orders", description = "Newest first.")
    @GetMapping("/purchase-orders")
    PageResponse<PurchaseOrderSummaryResponse> orders(
            @RequestParam(required = false) PurchaseOrder.Status status, @RequestParam(required = false) UUID supplierId,
            @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        var newestFirst = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by("createdAt").descending().and(Sort.by("id")));
        return PageResponse.of(purchasing.search(status, supplierId, newestFirst), PurchaseOrderSummaryResponse::of);
    }

    @GetMapping("/purchase-orders/{id}")
    PurchaseOrderResponse order(@PathVariable UUID id) {
        return PurchaseOrderResponse.of(purchasing.get(id));
    }

    @Operation(summary = "Start a purchase order", description = "It is a draft until it is placed.")
    @PostMapping("/purchase-orders")
    @ResponseStatus(HttpStatus.CREATED)
    PurchaseOrderResponse create(@Valid @RequestBody PurchaseOrderRequest request) {
        return PurchaseOrderResponse.of(purchasing.create(request.supplierId(), request.expectedOn(), request.notes(), request.lines()));
    }

    @PutMapping("/purchase-orders/{id}")
    PurchaseOrderResponse update(@PathVariable UUID id, @Valid @RequestBody PurchaseOrderRequest request) {
        return PurchaseOrderResponse.of(
                purchasing.updateDraft(id, request.supplierId(), request.expectedOn(), request.notes(), request.lines()));
    }

    @Operation(summary = "Mark a draft as sent to the supplier")
    @PostMapping("/purchase-orders/{id}/place")
    PurchaseOrderResponse place(@PathVariable UUID id) {
        return PurchaseOrderResponse.of(purchasing.place(id));
    }

    @Operation(summary = "Record goods that arrived", description = "Adds them to stock. An order can arrive in several deliveries.")
    @PostMapping("/purchase-orders/{id}/receive")
    PurchaseOrderResponse receive(@PathVariable UUID id, @Valid @RequestBody ReceiveRequest request) {
        return PurchaseOrderResponse.of(purchasing.receive(id, request.supplierInvoiceNumber(), request.items().stream()
                .map(i -> new Delivery(i.variantId(), i.quantity(), i.batchNumber(), i.manufacturedOn(), i.expiresOn())).toList()));
    }

    @Operation(summary = "Close a short delivery", description = "For when the rest is not coming.")
    @PostMapping("/purchase-orders/{id}/close")
    PurchaseOrderResponse close(@PathVariable UUID id) {
        return PurchaseOrderResponse.of(purchasing.close(id));
    }

    @PostMapping("/purchase-orders/{id}/cancel")
    PurchaseOrderResponse cancel(@PathVariable UUID id) {
        return PurchaseOrderResponse.of(purchasing.cancel(id));
    }
}
