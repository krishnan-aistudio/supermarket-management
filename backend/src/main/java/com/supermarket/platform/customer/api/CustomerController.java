package com.supermarket.platform.customer.api;

import com.supermarket.platform.common.validation.PhoneNumbers;
import com.supermarket.platform.common.web.CurrentUser;
import com.supermarket.platform.customer.application.CustomerService;
import com.supermarket.platform.customer.domain.CustomerAddress;
import com.supermarket.platform.customer.domain.CustomerProfile;
import com.supermarket.platform.customer.domain.CustomerProfile.DietaryPreference;
import com.supermarket.platform.customer.domain.CustomerProfile.SubstitutionPolicy;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Customer")
@RestController
@RequestMapping("/api/v1/customers/me")
@PreAuthorize("hasAuthority('shop:use')")
class CustomerController {

    record PreferencesRequest(
            @Min(1) @Max(30) Short householdSize,
            @NotNull DietaryPreference dietaryPreference,
            @NotNull @Size(max = 20) List<@NotBlank @Size(max = 60) String> allergies,
            @NotNull SubstitutionPolicy substitutionPolicy,
            @NotNull Boolean marketingOptIn) {
    }

    record ProfileResponse(@Nullable Short householdSize, DietaryPreference dietaryPreference, List<String> allergies,
                           SubstitutionPolicy substitutionPolicy, boolean marketingOptIn,
                           String referralCode, int loyaltyPoints) {
        static ProfileResponse of(CustomerProfile p) {
            return new ProfileResponse(p.getHouseholdSize(), p.getDietaryPreference(), p.getAllergies(),
                    p.getSubstitutionPolicy(), p.isMarketingOptIn(), p.getReferralCode(), p.getLoyaltyPointsBalance());
        }
    }

    record AddressRequest(
            @NotBlank @Size(max = 40) @Schema(example = "Home") String label,
            @NotBlank @Size(max = 120) String recipientName,
            @NotBlank @Size(max = 20) @Schema(example = "9876543210") String recipientPhone,
            @NotBlank @Size(max = 200) String line1,
            @Size(max = 200) String line2,
            @Size(max = 120) String landmark,
            @NotBlank @Size(max = 80) String city,
            @NotBlank @Size(max = 80) String state,
            @NotNull @Pattern(regexp = "[1-9][0-9]{5}", message = "must be a 6-digit PIN code")
            @Schema(example = "682001") String pincode,
            @DecimalMin("-90") @DecimalMax("90") @Digits(integer = 2, fraction = 6) BigDecimal latitude,
            @DecimalMin("-180") @DecimalMax("180") @Digits(integer = 3, fraction = 6) BigDecimal longitude,
            @Size(max = 300) String deliveryInstructions,
            @Schema(description = "Makes this the default. The first address always is.") boolean makeDefault) {

        @AssertTrue(message = "latitude and longitude must be given together")
        @Schema(hidden = true)
        boolean isLocationComplete() {
            return (latitude == null) == (longitude == null);
        }

        CustomerAddress.Details toDetails(PhoneNumbers phones) {
            return new CustomerAddress.Details(label, recipientName, phones.normalize(recipientPhone), line1, line2, landmark,
                    city, state, pincode, latitude, longitude, deliveryInstructions);
        }
    }

    record AddressResponse(UUID id, String label, String recipientName, String recipientPhone, String line1,
                           @Nullable String line2, @Nullable String landmark, String city, String state, String pincode,
                           @Nullable BigDecimal latitude, @Nullable BigDecimal longitude, @Nullable String deliveryInstructions, boolean isDefault) {
        static AddressResponse of(CustomerAddress address) {
            CustomerAddress.Details d = address.getDetails();
            return new AddressResponse(address.getId(), d.label(), d.recipientName(), d.recipientPhone(), d.line1(), d.line2(),
                    d.landmark(), d.city(), d.state(), d.pincode(), d.latitude(), d.longitude(), d.deliveryInstructions(),
                    address.isDefaultAddress());
        }
    }

    private final CustomerService customers;
    private final PhoneNumbers phones;

    CustomerController(CustomerService customers, PhoneNumbers phones) {
        this.customers = customers;
        this.phones = phones;
    }

    @Operation(summary = "My shopping preferences, referral code and loyalty points")
    @GetMapping("/profile")
    ProfileResponse profile() {
        return ProfileResponse.of(customers.profile(CurrentUser.get().id()));
    }

    @Operation(summary = "Replace my family shopping preferences")
    @PutMapping("/preferences")
    ProfileResponse updatePreferences(@Valid @RequestBody PreferencesRequest request) {
        return ProfileResponse.of(customers.updatePreferences(CurrentUser.get().id(), request.householdSize(),
                request.dietaryPreference(), request.allergies(), request.substitutionPolicy(), request.marketingOptIn()));
    }

    @GetMapping("/addresses")
    List<AddressResponse> addresses() {
        return customers.addresses(CurrentUser.get().id()).stream().map(AddressResponse::of).toList();
    }

    @PostMapping("/addresses")
    @ResponseStatus(HttpStatus.CREATED)
    AddressResponse addAddress(@Valid @RequestBody AddressRequest request) {
        return AddressResponse.of(customers.addAddress(
                CurrentUser.get().id(), request.toDetails(phones), request.makeDefault()));
    }

    @PutMapping("/addresses/{id}")
    AddressResponse updateAddress(@PathVariable UUID id, @Valid @RequestBody AddressRequest request) {
        return AddressResponse.of(customers.updateAddress(
                CurrentUser.get().id(), id, request.toDetails(phones), request.makeDefault()));
    }

    @PostMapping("/addresses/{id}/default")
    AddressResponse makeDefault(@PathVariable UUID id) {
        return AddressResponse.of(customers.makeDefault(CurrentUser.get().id(), id));
    }

    @DeleteMapping("/addresses/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteAddress(@PathVariable UUID id) {
        customers.deleteAddress(CurrentUser.get().id(), id);
    }
}
