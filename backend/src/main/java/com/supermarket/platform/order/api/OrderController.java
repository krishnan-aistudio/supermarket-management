package com.supermarket.platform.order.api;

import com.supermarket.platform.common.web.CurrentUser;
import com.supermarket.platform.common.web.PageResponse;
import com.supermarket.platform.delivery.domain.DeliveryType;
import com.supermarket.platform.order.application.CheckoutService;
import com.supermarket.platform.order.application.CustomerOrderService;
import com.supermarket.platform.order.application.InvoiceService;
import com.supermarket.platform.order.application.IssueService;
import com.supermarket.platform.order.application.OrderPaymentService;
import com.supermarket.platform.order.application.OrderQueries;
import com.supermarket.platform.order.application.OrderViews.OrderDetail;
import com.supermarket.platform.order.application.OrderViews.OrderSummary;
import com.supermarket.platform.order.domain.OrderIssue;
import com.supermarket.platform.payment.application.PaymentService;
import com.supermarket.platform.payment.domain.Payment;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@Tag(name = "Orders")
@RestController
@RequestMapping("/api/v1/orders")
@PreAuthorize("hasAuthority('shop:use')")
class OrderController {

    enum PayBy { COD, UPI, CARD }

    record PlaceOrderRequest(
            @NotNull UUID addressId,
            @NotNull DeliveryType deliveryType,
            @Schema(description = "For standard delivery") UUID slotId,
            @Schema(description = "For standard delivery") LocalDate deliveryDate,
            @NotNull PayBy paymentMethod,
            @Schema(description = "The total the customer saw. If it is different by now, no order is placed.")
            @NotNull @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal expectedTotal) {

        @AssertTrue(message = "standard delivery needs slotId and deliveryDate")
        @Schema(hidden = true)
        boolean isSlotChosen() {
            return deliveryType != DeliveryType.STANDARD || slotId != null && deliveryDate != null;
        }

        CheckoutService.Request toRequest() {
            return new CheckoutService.Request(addressId, deliveryType, slotId, deliveryDate, Payment.Method.valueOf(paymentMethod.name()),
                    expectedTotal);
        }
    }

    record PaymentProofRequest(@NotBlank @Size(max = 80) String paymentId, @NotBlank @Size(max = 200) String signature) {
    }

    record CancelOrderRequest(@NotBlank @Size(max = 300) String reason) {
    }

    @Schema(description = "What could not be put in the cart again, by name")
    record ReorderResult(List<String> unavailable) {
    }

    record ProblemRequest(@NotNull UUID itemId, @NotNull OrderIssue.Type type,
                          @NotNull @Positive @Digits(integer = 9, fraction = 3) BigDecimal quantity, @Size(max = 500) String description) {
    }

    record ReportRequest(@NotEmpty @Size(max = 100) List<@NotNull @Valid ProblemRequest> problems) {
    }

    private final CheckoutService checkout;
    private final CustomerOrderService orders;
    private final OrderPaymentService payments;
    private final IssueService issues;
    private final OrderQueries queries;

    OrderController(CheckoutService checkout, CustomerOrderService orders, OrderPaymentService payments, IssueService issues, OrderQueries queries) {
        this.checkout = checkout;
        this.orders = orders;
        this.payments = payments;
        this.issues = issues;
        this.queries = queries;
    }

    @Operation(summary = "Order what is in my cart", description = """
            Send a new random `Idempotency-Key` for each checkout, and the same one when you try again: it never makes a second order. \
            Stock is held at once. For UPI and cards, open the payment next.""")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    OrderDetail place(@RequestHeader("Idempotency-Key") @Pattern(regexp = "[A-Za-z0-9_-]{8,64}") String key,
                      @Valid @RequestBody PlaceOrderRequest request) {
        UUID user = CurrentUser.get().id();
        return queries.mine(user, checkout.place(user, key, request.toRequest()));
    }

    @Operation(summary = "My orders", description = "Newest first.")
    @GetMapping("/my-orders")
    PageResponse<OrderSummary> mine(@RequestParam(defaultValue = "0") @Min(0) @Max(10_000) int page,
                                    @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return PageResponse.of(queries.mine(CurrentUser.get().id(), PageRequest.of(page, size)), Function.identity());
    }

    @GetMapping("/{id}")
    OrderDetail order(@PathVariable UUID id) {
        return queries.mine(CurrentUser.get().id(), id);
    }

    @Operation(summary = "Open the online payment of an order", description = "Also to try again after a payment failed.")
    @PostMapping("/{id}/payment")
    PaymentService.PaymentSession openPayment(@PathVariable UUID id) {
        return payments.open(CurrentUser.get().id(), id);
    }

    @Operation(summary = "Hand in the proof of payment that the gateway gave the app",
            description = "If `paymentStatus` is still PENDING in the reply, the gateway needs a moment. Read the order again.")
    @PostMapping("/{id}/payment/confirm")
    OrderDetail confirmPayment(@PathVariable UUID id, @Valid @RequestBody PaymentProofRequest request) {
        payments.confirm(CurrentUser.get().id(), id, request.paymentId(), request.signature());
        return order(id);
    }

    @Operation(summary = "Cancel my order", description = "Possible until the store starts to pick it. A payment is refunded.")
    @PostMapping("/{id}/cancel")
    OrderDetail cancel(@PathVariable UUID id, @Valid @RequestBody CancelOrderRequest request) {
        orders.cancel(CurrentUser.get().id(), id, request.reason());
        return order(id);
    }

    @Operation(summary = "Put the products of an earlier order in my cart")
    @PostMapping("/{id}/reorder")
    ReorderResult reorder(@PathVariable UUID id) {
        return new ReorderResult(orders.reorder(CurrentUser.get().id(), id));
    }

    @Operation(summary = "Report missing or damaged products", description = "Send the problems as a JSON part called `report`, and a photo as `file` if there is one.")
    @PostMapping(path = "/{id}/issues", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    OrderDetail report(@PathVariable UUID id, @Valid @RequestPart ReportRequest report, @RequestPart(required = false) MultipartFile file)
            throws IOException {
        issues.report(CurrentUser.get().id(), id, report.problems().stream()
                .map(p -> new IssueService.Problem(p.itemId(), p.type(), p.quantity(), p.description())).toList(), file == null ? null : file.getBytes());
        return order(id);
    }

    @Operation(summary = "Download an invoice")
    @GetMapping(path = "/{id}/invoice", produces = MediaType.APPLICATION_PDF_VALUE)
    ResponseEntity<byte[]> invoice(@PathVariable UUID id) {
        return pdf(queries.myInvoice(CurrentUser.get().id(), id));
    }

    static ResponseEntity<byte[]> pdf(InvoiceService.Document document) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(document.fileName()).build().toString())
                .body(document.pdf());
    }
}
