package com.supermarket.platform.common.validation;

import com.google.i18n.phonenumbers.NumberParseException;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import com.google.i18n.phonenumbers.PhoneNumberUtil.PhoneNumberFormat;
import com.google.i18n.phonenumbers.PhoneNumberUtil.PhoneNumberType;
import com.google.i18n.phonenumbers.Phonenumber.PhoneNumber;
import com.supermarket.platform.common.error.ApiException;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.stereotype.Component;

/**
 * Accepts a mobile number however it is typed and returns it in E.164 form.
 * Only one country is served, which also stops fraudsters from billing us for SMS to premium foreign numbers.
 */
@Component
public class PhoneNumbers {

    @ConfigurationProperties("app.phone")
    public record Settings(@DefaultValue("IN") String region) {
    }

    private final PhoneNumberUtil util = PhoneNumberUtil.getInstance();
    private final String region;

    public PhoneNumbers(Settings settings) {
        this.region = settings.region();
    }

    public String normalize(String input) {
        try {
            PhoneNumber number = util.parse(input, region);
            PhoneNumberType type = util.getNumberType(number);
            boolean mobile = type == PhoneNumberType.MOBILE || type == PhoneNumberType.FIXED_LINE_OR_MOBILE;
            if (mobile && util.isValidNumberForRegion(number, region)) {
                return util.format(number, PhoneNumberFormat.E164);
            }
        } catch (NumberParseException e) {
            // Reported below, like any other invalid number.
        }
        throw ApiException.badRequest("INVALID_PHONE", "Enter a valid mobile number.");
    }
}
