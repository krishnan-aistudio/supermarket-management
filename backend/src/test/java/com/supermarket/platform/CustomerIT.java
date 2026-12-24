package com.supermarket.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

class CustomerIT extends IntegrationTest {

    @Test
    void savesFamilyPreferences() {
        String token = customerToken();
        Reply saved = put("/customers/me/preferences", token, Map.of("householdSize", 4, "dietaryPreference", "VEGETARIAN",
                "allergies", List.of("Peanut", "Gluten"), "substitutionPolicy", "NEVER", "marketingOptIn", true));
        assertThat(saved.status()).isEqualTo(200);

        Reply profile = get("/customers/me/profile", token);
        assertThat(profile.text("/householdSize")).isEqualTo("4");
        assertThat(profile.text("/dietaryPreference")).isEqualTo("VEGETARIAN");
        assertThat(profile.body().at("/allergies").toString()).isEqualTo("[\"Peanut\",\"Gluten\"]");
    }

    @Test
    void keepsExactlyOneDefaultAddress() {
        String token = customerToken();
        String home = post("/customers/me/addresses", token, address("Home", false)).text("/id");
        String work = post("/customers/me/addresses", token, address("Work", false)).text("/id");
        assertThat(defaultLabels(token)).containsExactly("Home");

        assertThat(post("/customers/me/addresses/" + work + "/default", token, null).status()).isEqualTo(200);
        assertThat(defaultLabels(token)).containsExactly("Work");

        assertThat(put("/customers/me/addresses/" + home, token, address("Old home", true)).status()).isEqualTo(200);
        assertThat(defaultLabels(token)).containsExactly("Old home");

        assertThat(call(HttpMethod.DELETE, "/customers/me/addresses/" + home, token, null).status()).isEqualTo(204);
        assertThat(defaultLabels(token)).containsExactly("Work");
    }

    @Test
    void storesTheMapLocationAndNormalisesThePhone() {
        Reply saved = post("/customers/me/addresses", customerToken(), address("Home", false));
        assertThat(saved.status()).isEqualTo(201);
        assertThat(saved.body().at("/latitude").decimalValue()).isEqualByComparingTo("9.931233");
        assertThat(saved.text("/recipientPhone")).isEqualTo("+919876543210");
    }

    @Test
    void rejectsBadPincodeAndHalfALocation() {
        var body = address("Home", false);
        body.put("pincode", "012345");
        body.remove("longitude");
        Reply reply = post("/customers/me/addresses", customerToken(), body);
        assertThat(reply.status()).isEqualTo(400);
        assertThat(reply.body().at("/errors").findValuesAsString("field")).containsExactlyInAnyOrder("pincode", "locationComplete");
    }

    @Test
    void customersCannotReachEachOthersAddresses() {
        String owner = customerToken();
        String id = post("/customers/me/addresses", owner, address("Home", false)).text("/id");
        String stranger = customerToken();

        assertThat(put("/customers/me/addresses/" + id, stranger, address("Mine now", true)).status()).isEqualTo(404);
        assertThat(post("/customers/me/addresses/" + id + "/default", stranger, null).status()).isEqualTo(404);
        assertThat(call(HttpMethod.DELETE, "/customers/me/addresses/" + id, stranger, null).status()).isEqualTo(404);
        assertThat(defaultLabels(owner)).containsExactly("Home");
    }

    @Test
    void limitsTheAddressBook() {
        String token = customerToken();
        for (int i = 0; i < 20; i++) {
            assertThat(post("/customers/me/addresses", token, address("A" + i, false)).status()).isEqualTo(201);
        }
        assertThat(post("/customers/me/addresses", token, address("One more", false)).code()).isEqualTo("ADDRESS_LIMIT");
    }

    private List<String> defaultLabels(String token) {
        return get("/customers/me/addresses", token).body().valueStream()
                .filter(a -> a.get("isDefault").asBoolean()).map(a -> a.get("label").asString()).toList();
    }

    private static Map<String, Object> address(String label, boolean makeDefault) {
        return new HashMap<>(Map.of("label", label, "recipientName", "Asha Nair", "recipientPhone", "098765 43210",
                "line1", "12 Marine Drive", "city", "Kochi", "state", "Kerala", "pincode", "682001",
                "latitude", 9.931233, "longitude", 76.267303, "makeDefault", makeDefault));
    }
}
