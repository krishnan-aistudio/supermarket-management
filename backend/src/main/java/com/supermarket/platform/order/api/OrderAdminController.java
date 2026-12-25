package com.supermarket.platform.order.api;

import com.supermarket.platform.common.web.PageResponse;
import com.supermarket.platform.order.application.FulfilmentService;
import com.supermarket.platform.order.application.IssueService;
import com.supermarket.platform.order.application.OrderQueries;
import com.supermarket.platform.order.application.OrderQueries.Filter;
import com.supermarket.platform.order.application.OrderViews.RefundView;
import com.supermarket.platform.order.application.OrderViews.StaffIssue;
import com.supermarket.platform.order.application.OrderViews.StaffOrderDetail;
import com.supermarket.platform.order.application.OrderViews.StaffOrderSummary;
import com.supermarket.platform.order.domain.CustomerOrder.PaymentStatus;
import com.supermarket.platform.order.domain.OrderIssue;
import com.supermarket.platform.order.domain.OrderStatus;
import com.supermarket.platform.payment.application.RefundService;
import com.supermarket.platform.payment.domain.Payment;
import com.supermarket.platform.payment.domain.Refund;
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
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Admin: orders and refunds")
@RestController
@RequestMapping("/api/v1/admin")
class OrderAdminController {

    private static final String VIEW = "hasAuthority('orders:view')";
    private static final String MANAGE = "hasAuthority('orders:manage')";
    private static final String PACK = "hasAuthority('orders:pack')";
    private static final String REFUND = "hasAuthority('refunds:manage')";

    record ReasonRequest(@NotBlank @Size(max = 300) String reason) {
    }

    record PickedItemRequest(@NotNull UUID itemId, @NotNull @DecimalMin("0") @Digits(integer = 9, fraction = 3) BigDecimal quantity) {
    }

    record PackRequest(@Schema(description = "Only the items of which there was not enough") @NotNull @Size(max = 100)
                       List<@NotNull @Valid PickedItemRequest> shortItems) {
    }

    enum DeliveryReport { PICKED_UP, OUT_FOR_DELIVERY, ARRIVING_SOON, DELIVERED, DELIVERY_FAILED, RETURNED }

    record DeliveryReportRequest(@NotNull DeliveryReport status, @Size(max = 300) String note,
                                 @Schema(description = "For RETURNED: the goods can be sold again") boolean restock) {
    }

    record RefundRequest(@NotNull @Positive @Digits(integer = 10, fraction = 2) BigDecimal amount, @NotBlank @Size(max = 300) String reason) {
    }

    record RefundPaidRequest(@Schema(description = "How it was given back, such as a UPI reference") @NotBlank @Size(max = 100) String reference) {
    }

    record ApproveIssueRequest(
            @Schema(description = "Leave out to give back what the customer paid for these products")
            @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal refundAmount,
            @Size(max = 500) String resolution) {
    }

    record RejectIssueRequest(@NotBlank @Size(max = 500) String resolution) {
    }

    record StaffRefund(RefundView refund, UUID orderId, Payment.Method paymentMethod) {
        static StaffRefund of(Refund refund) {
            return new StaffRefund(OrderQueries.view(refund), refund.getPayment().getOrderId(), refund.getPayment().getMethod());
        }
    }

    private final OrderQueries queries;
    private final FulfilmentService fulfilment;
    private final IssueService issues;
    private final RefundService refunds;

    OrderAdminController(OrderQueries queries, FulfilmentService fulfilment, IssueService issues, RefundService refunds) {
        this.queries = queries;
        this.fulfilment = fulfilment;
        this.issues = issues;
        this.refunds = refunds;
    }

    @Operation(summary = "Find orders", description = "Newest first. `search` matches an order number, or a customer's name or phone. Dates are days at the store.")
    @GetMapping("/orders")
    @PreAuthorize(VIEW)
    PageResponse<StaffOrderSummary> orders(
            @RequestParam(required = false) List<OrderStatus> status,
            @RequestParam(required = false) PaymentStatus paymentStatus,
            @RequestParam(required = false) Payment.Method paymentMethod,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            @RequestParam(required = false) @Size(max = 100) String search,
            @RequestParam(defaultValue = "0") @Min(0) @Max(10_000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return PageResponse.of(queries.search(new Filter(status, paymentStatus, paymentMethod, from, to, search), PageRequest.of(page, size)),
                Function.identity());
    }

    @GetMapping("/orders/{id}")
    @PreAuthorize(VIEW)
    StaffOrderDetail orderForStaff(@PathVariable UUID id) {
        return queries.forStaff(id);
    }

    @Operation(summary = "Accept an order", description = "Online orders must be paid first.")
    @PostMapping("/orders/{id}/confirm")
    @PreAuthorize(MANAGE)
    StaffOrderDetail confirm(@PathVariable UUID id) {
        fulfilment.confirm(id);
        return queries.forStaff(id);
    }

    @Operation(summary = "Reject or cancel an order", description = "Until it leaves the store. Stock, slot and coupon are freed, and a payment is refunded.")
    @PostMapping("/orders/{id}/cancel")
    @PreAuthorize(MANAGE)
    StaffOrderDetail cancelForStaff(@PathVariable UUID id, @Valid @RequestBody ReasonRequest request) {
        fulfilment.cancel(id, request.reason());
        return queries.forStaff(id);
    }

    @Operation(summary = "Start to pick an order", description = "Records you as its packer.")
    @PostMapping("/orders/{id}/start-picking")
    @PreAuthorize(PACK)
    StaffOrderDetail startPicking(@PathVariable UUID id) {
        fulfilment.startPicking(id);
        return queries.forStaff(id);
    }

    @Operation(summary = "Record that an order is packed", description = "Takes the goods out of stock. The customer does not pay for items that were short.")
    @PostMapping("/orders/{id}/pack")
    @PreAuthorize(PACK)
    StaffOrderDetail pack(@PathVariable UUID id, @Valid @RequestBody PackRequest request) {
        fulfilment.pack(id, request.shortItems().stream()
                .collect(Collectors.toMap(PickedItemRequest::itemId, PickedItemRequest::quantity, BigDecimal::min)));
        return queries.forStaff(id);
    }

    @PostMapping("/orders/{id}/ready")
    @PreAuthorize(PACK)
    StaffOrderDetail ready(@PathVariable UUID id) {
        fulfilment.ready(id);
        return queries.forStaff(id);
    }

    @Operation(summary = "Report how a delivery went", description = "For when the delivery partner cannot do it in the app. The invoice is issued when the order goes out. For cash on delivery, DELIVERED means the cash was received.")
    @PostMapping("/orders/{id}/delivery-status")
    @PreAuthorize("hasAuthority('delivery:manage')")
    StaffOrderDetail reportDelivery(@PathVariable UUID id, @Valid @RequestBody DeliveryReportRequest request) {
        fulfilment.reportDelivery(id, OrderStatus.valueOf(request.status().name()), request.note(), request.restock());
        return queries.forStaff(id);
    }

    @Operation(summary = "Print an invoice")
    @GetMapping(path = "/orders/{id}/invoice", produces = MediaType.APPLICATION_PDF_VALUE)
    @PreAuthorize(VIEW)
    ResponseEntity<byte[]> invoiceForStaff(@PathVariable UUID id) {
        return OrderController.pdf(queries.invoice(id));
    }

    @Operation(summary = "Refund part or all of an order", description = "Online payments go back by themselves. For cash, give it back and then mark the refund as paid.")
    @PostMapping("/orders/{id}/refunds")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(REFUND)
    StaffRefund refund(@PathVariable UUID id, @Valid @RequestBody RefundRequest request) {
        return StaffRefund.of(refunds.request(id, request.amount(), request.reason(), null));
    }

    @GetMapping("/refunds")
    @PreAuthorize(REFUND)
    PageResponse<StaffRefund> refunds(@RequestParam(required = false) Refund.Status status,
                                      @RequestParam(defaultValue = "0") @Min(0) int page,
                                      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return PageResponse.of(refunds.search(status, newestFirst(page, size)), StaffRefund::of);
    }

    @Operation(summary = "Mark a cash refund as paid")
    @PostMapping("/refunds/{id}/paid")
    @PreAuthorize(REFUND)
    StaffRefund refundPaid(@PathVariable UUID id, @Valid @RequestBody RefundPaidRequest request) {
        return StaffRefund.of(refunds.completeByHand(id, request.reference()));
    }

    @Operation(summary = "Missing and damaged products that customers reported")
    @GetMapping("/order-issues")
    @PreAuthorize(VIEW)
    PageResponse<StaffIssue> issues(@RequestParam(required = false) OrderIssue.Status status,
                                    @RequestParam(defaultValue = "0") @Min(0) int page,
                                    @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return PageResponse.of(queries.issues(status, newestFirst(page, size)), Function.identity());
    }

    @Operation(summary = "Accept a report and refund it")
    @PostMapping("/order-issues/{id}/approve")
    @PreAuthorize(REFUND)
    StaffIssue approveIssue(@PathVariable UUID id, @Valid @RequestBody ApproveIssueRequest request) {
        issues.approve(id, request.refundAmount(), request.resolution());
        return queries.issue(id);
    }

    @PostMapping("/order-issues/{id}/reject")
    @PreAuthorize(REFUND)
    StaffIssue rejectIssue(@PathVariable UUID id, @Valid @RequestBody RejectIssueRequest request) {
        issues.reject(id, request.resolution());
        return queries.issue(id);
    }

    private static PageRequest newestFirst(int page, int size) {
        return PageRequest.of(page, size, Sort.by("createdAt").descending().and(Sort.by("id")));
    }
}
