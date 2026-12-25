package com.supermarket.platform.dispatch.api;

import com.supermarket.platform.common.validation.PhoneNumbers;
import com.supermarket.platform.common.web.PageResponse;
import com.supermarket.platform.dispatch.application.AssignmentService;
import com.supermarket.platform.dispatch.application.DispatchQueries;
import com.supermarket.platform.dispatch.application.DispatchSettingsService;
import com.supermarket.platform.dispatch.application.DispatchViews.Candidate;
import com.supermarket.platform.dispatch.application.DispatchViews.PartnerView;
import com.supermarket.platform.dispatch.application.DispatchViews.Performance;
import com.supermarket.platform.dispatch.application.DispatchViews.RoutePoint;
import com.supermarket.platform.dispatch.application.DispatchViews.StaffAssignment;
import com.supermarket.platform.dispatch.application.PartnerService;
import com.supermarket.platform.dispatch.application.PartnerService.Terms;
import com.supermarket.platform.dispatch.application.PartnerService.Vehicle;
import com.supermarket.platform.dispatch.domain.DeliveryAssignment;
import com.supermarket.platform.dispatch.domain.DeliveryPartner;
import com.supermarket.platform.dispatch.domain.DispatchSettings;
import com.supermarket.platform.dispatch.domain.VehicleType;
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
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@Tag(name = "Admin: delivery partners and assignments")
@RestController
@RequestMapping("/api/v1/admin/delivery")
@PreAuthorize("hasAuthority('delivery:manage')")
class DispatchAdminController {

    record VehicleRequest(@NotNull VehicleType type,
                          @Schema(description = "Leave out for a bicycle", example = "KL07AB1234")
                          @Size(max = 20) @Pattern(regexp = "[A-Za-z0-9 -]*", message = "must be letters and digits") String registrationNumber,
                          @NotNull @Positive @Digits(integer = 5, fraction = 2) BigDecimal capacityKg) {
    }

    record PartnerTermsRequest(@NotBlank @Size(max = 30) String licenceNumber, @NotNull LocalDate licenceExpiresOn,
                               @Schema(description = "How many orders they may have at once") @Min(1) @Max(20) int maxActiveDeliveries,
                               @Schema(description = "Leave empty for everywhere") @NotNull @Size(max = 100) Set<@NotNull UUID> zoneIds,
                               @NotNull @Valid VehicleRequest vehicle) {
        Terms toTerms() {
            return new Terms(licenceNumber, licenceExpiresOn, maxActiveDeliveries, zoneIds,
                    new Vehicle(vehicle.type(), vehicle.registrationNumber(), vehicle.capacityKg()));
        }
    }

    record RegisterPartnerRequest(@NotBlank @Size(max = 20) @Schema(example = "9876543210") String phone, @NotBlank @Size(max = 120) String fullName,
                                  @NotNull @Valid PartnerTermsRequest terms) {
    }

    record UpdatePartnerRequest(@Schema(description = "Leave out to keep it. A new number signs them out.") @Size(max = 20) String phone,
                                @Size(max = 120) @Pattern(regexp = ".*\\S.*", message = "must not be blank") String fullName,
                                @NotNull @Valid PartnerTermsRequest terms) {
    }

    record AssignRequest(@NotNull UUID orderId, @Schema(description = "Leave out to choose the best one") UUID partnerId) {
    }

    record DispatchSettingsRequest(@Schema(description = "Offer orders by themselves as soon as they are ready") @NotNull Boolean automatic,
                                   @Schema(description = "How long a partner has to answer") @Min(20) @Max(900) int offerSeconds,
                                   @Schema(description = "Paid for each delivery. Leave both out to hide earnings.")
                                   @DecimalMin("0") @Digits(integer = 6, fraction = 2) BigDecimal baseEarning,
                                   @DecimalMin("0") @Digits(integer = 6, fraction = 2) BigDecimal earningPerKm) {
    }

    record DispatchSettingsView(boolean automatic, int offerSeconds, @Nullable BigDecimal baseEarning, @Nullable BigDecimal earningPerKm) {
        static DispatchSettingsView of(DispatchSettings s) {
            return new DispatchSettingsView(s.isAutomatic(), s.getOfferSeconds(), s.getBaseEarning(), s.getEarningPerKm());
        }
    }

    private final PartnerService partners;
    private final AssignmentService assignments;
    private final DispatchSettingsService settings;
    private final DispatchQueries queries;
    private final PhoneNumbers phones;

    DispatchAdminController(PartnerService partners, AssignmentService assignments, DispatchSettingsService settings, DispatchQueries queries,
                            PhoneNumbers phones) {
        this.partners = partners;
        this.assignments = assignments;
        this.settings = settings;
        this.queries = queries;
        this.phones = phones;
    }

    @Operation(summary = "Find delivery partners", description = "`search` matches a name, phone number or partner code.")
    @GetMapping("/partners")
    PageResponse<PartnerView> partners(@RequestParam(required = false) DeliveryPartner.Status status,
                                       @RequestParam(required = false) Boolean onDuty,
                                       @RequestParam(required = false) @Size(max = 100) String search,
                                       @RequestParam(defaultValue = "0") @Min(0) @Max(10_000) int page,
                                       @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return PageResponse.of(queries.partners(status, onDuty, search, PageRequest.of(page, size)), Function.identity());
    }

    @GetMapping("/partners/{id}")
    PartnerView partner(@PathVariable UUID id) {
        return queries.partner(id);
    }

    @Operation(summary = "Register a delivery partner", description = "Makes their account and a partner code such as DP-0007. They sign in to the delivery app with a code sent to their phone.")
    @PostMapping("/partners")
    @ResponseStatus(HttpStatus.CREATED)
    PartnerView registerPartner(@Valid @RequestBody RegisterPartnerRequest request) {
        return queries.partner(partners.register(request.phone(), request.fullName().trim(), request.terms().toTerms()));
    }

    @PutMapping("/partners/{id}")
    PartnerView updatePartner(@PathVariable UUID id, @Valid @RequestBody UpdatePartnerRequest request) {
        PartnerView now = queries.partner(id);
        // Only what really changes, because a new number ends their sessions.
        String phone = request.phone() == null || phones.normalize(request.phone()).equals(now.phone()) ? null : request.phone();
        String name = request.fullName() == null || request.fullName().trim().equals(now.name()) ? null : request.fullName().trim();
        partners.update(id, name, phone, request.terms().toTerms());
        return queries.partner(id);
    }

    @PostMapping("/partners/{id}/activate")
    PartnerView activatePartner(@PathVariable UUID id) {
        partners.setActive(id, true);
        return queries.partner(id);
    }

    @Operation(summary = "Stop a partner from working", description = "Orders they have not collected go back to the store. It is refused while they carry one.")
    @PostMapping("/partners/{id}/deactivate")
    PartnerView deactivatePartner(@PathVariable UUID id) {
        partners.setActive(id, false);
        return queries.partner(id);
    }

    @Operation(summary = "Set the photo that customers see")
    @PutMapping(path = "/partners/{id}/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    PartnerView setPartnerPhoto(@PathVariable UUID id, @RequestPart MultipartFile file) throws IOException {
        partners.setPhoto(id, file.getBytes());
        return queries.partner(id);
    }

    @Operation(summary = "Upload a picture of the driving licence", description = "It is never public, and each time someone opens it is recorded.")
    @PutMapping(path = "/partners/{id}/licence-document", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    PartnerView setLicenceDocument(@PathVariable UUID id, @RequestPart MultipartFile file) throws IOException {
        partners.setLicenceDocument(id, file.getBytes());
        return queries.partner(id);
    }

    @GetMapping(path = "/partners/{id}/licence-document", produces = MediaType.IMAGE_JPEG_VALUE)
    ResponseEntity<byte[]> licenceDocument(@PathVariable UUID id) {
        return picture(partners.licenceDocument(id));
    }

    @Operation(summary = "How a partner did", description = "Both days are included.")
    @GetMapping("/partners/{id}/performance")
    Performance partnerPerformance(@PathVariable UUID id, @RequestParam LocalDate from, @RequestParam LocalDate to) {
        return queries.performance(id, from, to);
    }

    @Operation(summary = "Who could deliver an order", description = "The best comes first. `obstacles` says why someone is not chosen automatically.")
    @GetMapping("/orders/{orderId}/candidates")
    List<Candidate> deliveryCandidates(@PathVariable UUID orderId) {
        return assignments.candidates(orderId);
    }

    @Operation(summary = "Offer an order to a partner", description = "Takes it from whoever has it now, even when it is on its way. Without a partner, the best one is chosen.")
    @PostMapping("/assign")
    @ResponseStatus(HttpStatus.CREATED)
    StaffAssignment assignDelivery(@Valid @RequestBody AssignRequest request) {
        return queries.assignment(assignments.assign(request.orderId(), request.partnerId()));
    }

    @Operation(summary = "Assignments, the newest first")
    @GetMapping("/assignments")
    PageResponse<StaffAssignment> assignments(@RequestParam(required = false) DeliveryAssignment.Status status,
                                              @RequestParam(required = false) UUID partnerId,
                                              @RequestParam(required = false) UUID orderId,
                                              @RequestParam(defaultValue = "0") @Min(0) @Max(10_000) int page,
                                              @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return PageResponse.of(queries.assignments(status, partnerId, orderId, PageRequest.of(page, size)), Function.identity());
    }

    @Operation(summary = "The way a partner drove", description = "Kept for 30 days. Each time someone opens it is recorded.")
    @GetMapping("/assignments/{id}/route")
    List<RoutePoint> deliveryRoute(@PathVariable UUID id) {
        return queries.route(id);
    }

    @GetMapping(path = "/assignments/{id}/photo", produces = MediaType.IMAGE_JPEG_VALUE)
    ResponseEntity<byte[]> deliveryPhoto(@PathVariable UUID id) {
        return picture(queries.photo(id));
    }

    @GetMapping("/settings")
    DispatchSettingsView dispatchSettings() {
        return DispatchSettingsView.of(settings.current());
    }

    @PutMapping("/settings")
    DispatchSettingsView changeDispatchSettings(@Valid @RequestBody DispatchSettingsRequest r) {
        return DispatchSettingsView.of(settings.save(r.automatic(), r.offerSeconds(), r.baseEarning(), r.earningPerKm()));
    }

    private static ResponseEntity<byte[]> picture(byte[] jpeg) {
        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).cacheControl(CacheControl.noStore()).body(jpeg);
    }
}
