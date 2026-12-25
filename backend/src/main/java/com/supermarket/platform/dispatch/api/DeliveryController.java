package com.supermarket.platform.dispatch.api;

import com.supermarket.platform.common.geo.GeoPoint;
import com.supermarket.platform.common.web.CurrentUser;
import com.supermarket.platform.dispatch.application.AssignmentService;
import com.supermarket.platform.dispatch.application.AssignmentService.Step;
import com.supermarket.platform.dispatch.application.DispatchQueries;
import com.supermarket.platform.dispatch.application.DispatchViews.DeliveryDay;
import com.supermarket.platform.dispatch.application.DispatchViews.PartnerAssignment;
import com.supermarket.platform.dispatch.application.DispatchViews.PartnerProfile;
import com.supermarket.platform.dispatch.application.LocationService;
import com.supermarket.platform.dispatch.application.PartnerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@Tag(name = "Delivery partner app")
@RestController
@RequestMapping("/api/v1/delivery")
@PreAuthorize("hasAuthority('delivery:perform')")
class DeliveryController {

    record PlaceRequest(@NotNull @DecimalMin("-90") @DecimalMax("90") BigDecimal latitude,
                        @NotNull @DecimalMin("-180") @DecimalMax("180") BigDecimal longitude) {
        GeoPoint toPoint() {
            return GeoPoint.of(latitude, longitude);
        }
    }

    record DutyRequest(@NotNull Boolean onDuty, @Schema(description = "Where you start, for picking orders close by") @Valid PlaceRequest position) {
    }

    record DeclineRequest(@Size(max = 300) String reason) {
    }

    record StepRequest(@NotNull Step status, @Schema(description = "For DELIVERY_FAILED") @Size(max = 300) String reason,
                       @Schema(description = "For DELIVERED: what the customer reads out from their app")
                       @Pattern(regexp = "\\d{4}", message = "must be four digits") String code,
                       @Schema(description = "For DELIVERED, when there is cash to collect") boolean cashCollected) {
    }

    record LocationRequest(@NotNull @DecimalMin("-90") @DecimalMax("90") BigDecimal latitude,
                           @NotNull @DecimalMin("-180") @DecimalMax("180") BigDecimal longitude,
                           @DecimalMin("0") @DecimalMax("99999") BigDecimal accuracyMetres,
                           @DecimalMin("0") @DecimalMax("100") BigDecimal speedMps,
                           @DecimalMin("0") @DecimalMax("360") BigDecimal headingDegrees,
                           @Schema(description = "When it was measured. Leave out for now.") Instant recordedAt) {
    }

    record TrackingReply(@Schema(description = "False: stop sending positions, there is nothing to deliver") boolean keepTracking) {
    }

    private final AssignmentService assignments;
    private final PartnerService partners;
    private final LocationService locations;
    private final DispatchQueries queries;

    DeliveryController(AssignmentService assignments, PartnerService partners, LocationService locations, DispatchQueries queries) {
        this.assignments = assignments;
        this.partners = partners;
        this.locations = locations;
        this.queries = queries;
    }

    @GetMapping("/me")
    PartnerProfile partnerProfile() {
        return queries.profile(me());
    }

    @Operation(summary = "Start or end work", description = "Ending it gives orders you have not collected back to the store. It is refused while you carry an order.")
    @PutMapping("/duty")
    PartnerProfile duty(@Valid @RequestBody DutyRequest request) {
        partners.setDuty(me(), request.onDuty(), request.position() == null ? null : request.position().toPoint());
        return queries.profile(me());
    }

    @Operation(summary = "Offers to answer and orders to deliver")
    @GetMapping("/assignments")
    List<PartnerAssignment> myAssignments() {
        return queries.current(me());
    }

    @Operation(summary = "Accept an offer", description = "The customer's name, number and address follow. Fails when the offer ran out or went to someone else.")
    @PostMapping("/assignments/{id}/accept")
    PartnerAssignment acceptAssignment(@PathVariable UUID id) {
        assignments.accept(me(), id);
        return queries.one(me(), id);
    }

    @Operation(summary = "Decline an offer", description = "The order goes to someone else.")
    @PostMapping("/assignments/{id}/reject")
    PartnerAssignment declineAssignment(@PathVariable UUID id, @Valid @RequestBody DeclineRequest request) {
        assignments.reject(me(), id, request.reason());
        return queries.one(me(), id);
    }

    @Operation(summary = "Report the next step", description = "DELIVERED needs the customer's code, and `cashCollected` if they had to pay. After five wrong codes the store has to finish the delivery.")
    @PostMapping("/assignments/{id}/status")
    PartnerAssignment reportStep(@PathVariable UUID id, @Valid @RequestBody StepRequest request) {
        assignments.report(me(), id, request.status(), request.reason(), request.code(), request.cashCollected());
        return queries.one(me(), id);
    }

    @Operation(summary = "Add a photo of the delivery", description = "Optional, while the order is on its way. A new one replaces the last. Only the store sees it.")
    @PostMapping(path = "/assignments/{id}/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    PartnerAssignment addDeliveryPhoto(@PathVariable UUID id, @RequestPart MultipartFile file) throws IOException {
        assignments.addPhoto(me(), id, file.getBytes());
        return queries.one(me(), id);
    }

    @Operation(summary = "Send where you are", description = "Every few seconds, only from accepting an order until it is delivered.")
    @PostMapping("/location")
    TrackingReply sendLocation(@Valid @RequestBody LocationRequest r) {
        return new TrackingReply(locations.report(me(), new LocationService.Fix(r.latitude(), r.longitude(), r.accuracyMetres(), r.speedMps(),
                r.headingDegrees(), r.recordedAt())));
    }

    @Operation(summary = "What you delivered on one day", description = "Today unless you name another. Earnings are there if the store pays by delivery.")
    @GetMapping("/day")
    DeliveryDay deliveryDay(@RequestParam(required = false) LocalDate date) {
        return queries.day(me(), date);
    }

    private static UUID me() {
        return CurrentUser.get().id();
    }
}
