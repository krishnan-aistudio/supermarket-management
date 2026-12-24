package com.supermarket.platform.store.api;

import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.common.validation.PhoneNumbers;
import com.supermarket.platform.store.application.StoreService;
import com.supermarket.platform.store.domain.Store;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import org.jspecify.annotations.Nullable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Store")
@RestController
@RequestMapping("/api/v1")
class StoreController {

    record StoreRequest(
            @NotBlank @Size(max = 120) String name,
            @Pattern(regexp = "[0-9]{2}[A-Z0-9]{13}", message = "must be a 15-character GSTIN") String gstin,
            @Pattern(regexp = "[0-9]{14}", message = "must be 14 digits") String fssaiNumber,
            @Size(max = 20) @Schema(example = "9876543210") String phone,
            @NotBlank @Size(max = 200) String addressLine1,
            @Size(max = 200) String addressLine2,
            @NotBlank @Size(max = 80) String city,
            @NotNull @Pattern(regexp = "[0-9]{2}", message = "must be a 2-digit GST state code")
            @Schema(example = "32") String stateCode,
            @NotNull @Pattern(regexp = "[1-9][0-9]{5}", message = "must be a 6-digit PIN code") String pincode,
            @NotNull @DecimalMin("-90") @DecimalMax("90") @Digits(integer = 2, fraction = 6) BigDecimal latitude,
            @NotNull @DecimalMin("-180") @DecimalMax("180") @Digits(integer = 3, fraction = 6) BigDecimal longitude) {

        Store.Details toDetails(PhoneNumbers phones) {
            return new Store.Details(name.trim(), gstin, fssaiNumber, phone == null ? null : phones.normalize(phone),
                    addressLine1, addressLine2, city, stateCode, pincode, latitude, longitude);
        }
    }

    record StoreResponse(String name, @Nullable String gstin, @Nullable String fssaiNumber, @Nullable String phone,
                         String addressLine1, @Nullable String addressLine2, String city, String stateCode, String pincode,
                         BigDecimal latitude, BigDecimal longitude) {
        static StoreResponse of(Store store) {
            Store.Details d = store.getDetails();
            return new StoreResponse(d.name(), d.gstin(), d.fssaiNumber(), d.phone(), d.addressLine1(), d.addressLine2(), d.city(),
                    d.stateCode(), d.pincode(), d.latitude(), d.longitude());
        }
    }

    private final StoreService stores;
    private final PhoneNumbers phones;

    StoreController(StoreService stores, PhoneNumbers phones) {
        this.stores = stores;
        this.phones = phones;
    }

    @Operation(summary = "The supermarket's name, contact and location")
    @SecurityRequirements
    @GetMapping("/store")
    StoreResponse get() {
        return stores.find().map(StoreResponse::of).orElseThrow(() -> ApiException.notFound("The store is not set up yet."));
    }

    @Operation(summary = "Set the supermarket's details", description = "Do this once before the first stock entry.")
    @PutMapping("/admin/store")
    @PreAuthorize("hasAuthority('settings:manage')")
    StoreResponse save(@Valid @RequestBody StoreRequest request) {
        return StoreResponse.of(stores.save(request.toDetails(phones)));
    }
}
