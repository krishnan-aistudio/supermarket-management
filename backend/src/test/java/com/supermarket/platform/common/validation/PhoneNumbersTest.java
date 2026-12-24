package com.supermarket.platform.common.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.supermarket.platform.common.error.ApiException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PhoneNumbersTest {

    private final PhoneNumbers phones = new PhoneNumbers(new PhoneNumbers.Settings("IN"));

    @ParameterizedTest
    @ValueSource(strings = {"9876543210", "09876543210", "+91 98765 43210", "+91-98765-43210", "919876543210"})
    void acceptsTheWaysPeopleTypeAMobileNumber(String input) {
        assertThat(phones.normalize(input)).isEqualTo("+919876543210");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "hello", "98765", "1234567890", "0484 2345678", "+1 202 555 0143", "98765432101234"})
    void rejectsEverythingElse(String input) {
        assertThatThrownBy(() -> phones.normalize(input)).isInstanceOf(ApiException.class);
    }
}
