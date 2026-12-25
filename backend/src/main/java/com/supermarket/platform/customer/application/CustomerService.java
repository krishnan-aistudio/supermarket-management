package com.supermarket.platform.customer.application;

import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.customer.domain.CustomerAddress;
import com.supermarket.platform.customer.domain.CustomerAddressRepository;
import com.supermarket.platform.customer.domain.CustomerProfile;
import com.supermarket.platform.customer.domain.CustomerProfile.DietaryPreference;
import com.supermarket.platform.customer.domain.CustomerProfile.SubstitutionPolicy;
import com.supermarket.platform.customer.domain.CustomerProfileRepository;
import com.supermarket.platform.user.application.CustomerAccountCreated;
import java.security.SecureRandom;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** A customer's preferences and address book. */
@Service
public class CustomerService {

    static final int MAX_ADDRESSES = 20;
    /** Without 0, O, 1, I and L, which people misread. */
    private static final String REFERRAL_ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";

    private final CustomerProfileRepository profiles;
    private final CustomerAddressRepository addresses;
    private final SecureRandom random = new SecureRandom();

    CustomerService(CustomerProfileRepository profiles, CustomerAddressRepository addresses) {
        this.profiles = profiles;
        this.addresses = addresses;
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    void createProfile(CustomerAccountCreated event) {
        String referralCode = random.ints(8, 0, REFERRAL_ALPHABET.length())
                .mapToObj(i -> String.valueOf(REFERRAL_ALPHABET.charAt(i))).collect(Collectors.joining());
        profiles.save(new CustomerProfile(event.userId(), referralCode));
    }

    @Transactional(readOnly = true)
    public CustomerProfile profile(UUID userId) {
        return profiles.findById(userId).orElseThrow(() -> ApiException.notFound("Customer profile not found."));
    }

    @Transactional
    public CustomerProfile updatePreferences(UUID userId, Short householdSize, DietaryPreference diet, List<String> allergies,
                                             SubstitutionPolicy substitution, boolean marketingOptIn) {
        CustomerProfile profile = profile(userId);
        profile.updatePreferences(householdSize, diet, allergies, substitution, marketingOptIn);
        return profile;
    }

    @Transactional(readOnly = true)
    public List<CustomerAddress> addresses(UUID userId) {
        return addresses.findByUserIdOrderByDefaultAddressDescCreatedAtDesc(userId);
    }

    @Transactional
    public CustomerAddress addAddress(UUID userId, CustomerAddress.Details details, boolean makeDefault) {
        long existing = addresses.countByUserId(userId);
        if (existing >= MAX_ADDRESSES) {
            throw ApiException.conflict("ADDRESS_LIMIT", "You can save up to " + MAX_ADDRESSES + " addresses.");
        }
        boolean isDefault = makeDefault || existing == 0;
        if (isDefault) {
            addresses.clearDefault(userId);
        }
        return addresses.save(new CustomerAddress(userId, details, isDefault));
    }

    @Transactional
    public CustomerAddress updateAddress(UUID userId, UUID addressId, CustomerAddress.Details details, boolean makeDefault) {
        if (makeDefault) {
            makeDefault(userId, addressId);
        }
        CustomerAddress address = address(userId, addressId);
        address.setDetails(details);
        return address;
    }

    @Transactional
    public CustomerAddress makeDefault(UUID userId, UUID addressId) {
        address(userId, addressId);
        addresses.clearDefault(userId);
        CustomerAddress address = address(userId, addressId);
        address.makeDefault();
        return address;
    }

    /** When the default address goes, the newest remaining one takes over. */
    @Transactional
    public void deleteAddress(UUID userId, UUID addressId) {
        CustomerAddress address = address(userId, addressId);
        addresses.delete(address);
        addresses.flush();
        if (address.isDefaultAddress()) {
            addresses.findFirstByUserIdOrderByCreatedAtDesc(userId).ifPresent(CustomerAddress::makeDefault);
        }
    }

    @Transactional(readOnly = true)
    public CustomerAddress address(UUID userId, UUID addressId) {
        return addresses.findByIdAndUserId(addressId, userId)
                .orElseThrow(() -> ApiException.notFound("Address not found."));
    }
}
