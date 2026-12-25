package com.supermarket.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

class DeliveryPartnerIT extends DeliveryFixture {

    @Test
    void registersAPartner() {
        String zone = place().zone();
        Map<String, Object> terms = terms(zone);
        Rider rahul = rider(terms);
        Reply seen = get("/admin/delivery/partners/" + rahul.id(), admin);
        assertThat(seen.text("/code")).matches("DP-\\d{4,}");
        assertThat(seen.text("/zoneIds/0")).isEqualTo(zone);
        assertThat(seen.text("/vehicle/type")).isEqualTo("SCOOTER");
        assertThat(values(get("/admin/delivery/partners?search=" + seen.text("/code").toLowerCase(), admin), "/items", "id")).containsExactly(rahul.id());
        assertThat(values(get("/admin/delivery/partners?onDuty=true&size=100", admin), "/items", "id")).doesNotContain(rahul.id());
        assertThat(get("/delivery/me", rahul.token()).text("/code")).isEqualTo(seen.text("/code"));

        assertThat(register(rahul.phone(), terms(zone)).code()).isEqualTo("ALREADY_REGISTERED");
        assertThat(register(newPhone(), terms(rahul.id())).code()).isEqualTo("UNKNOWN_ZONE");
        assertThat(register(newPhone(), terms).status()).as("the same licence").isEqualTo(409);
        Map<String, Object> sameVehicle = terms(zone);
        sameVehicle.put("vehicle", terms.get("vehicle"));
        assertThat(register(newPhone(), sameVehicle).code()).isEqualTo("VEHICLE_IN_USE");
        sameVehicle.put("vehicle", Map.of("type", "VAN", "capacityKg", 300));
        assertThat(register(newPhone(), sameVehicle).code()).isEqualTo("REGISTRATION_REQUIRED");
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where action = 'DELIVERY_PARTNER_REGISTERED' and entity_id = ?", Integer.class,
                rahul.id())).isEqualTo(1);
    }

    private Reply register(String phone, Map<String, Object> terms) {
        return post("/admin/delivery/partners", admin, Map.of("phone", phone, "fullName", "Someone", "terms", terms));
    }

    @Test
    void changesThePartnersVehicleAndNumber() {
        String zone = place().zone();
        Map<String, Object> terms = terms(zone);
        Rider rahul = rider(terms);
        Map<String, Object> bicycle = new HashMap<>(terms);
        bicycle.put("vehicle", Map.of("type", "BICYCLE", "capacityKg", 8));
        Reply changed = put("/admin/delivery/partners/" + rahul.id(), admin, Map.of("fullName", "Rahul D", "terms", bicycle));
        assertThat(changed.text("/name")).isEqualTo("Rahul D");
        assertThat(changed.text("/vehicle/type")).isEqualTo("BICYCLE");
        assertThat(get("/delivery/me", rahul.token()).status()).isEqualTo(200);
        assertThat(put("/admin/delivery/partners/" + rahul.id(), admin, Map.of("terms", terms)).text("/vehicle/type")).as("back to the scooter")
                .isEqualTo("SCOOTER");
        put("/admin/delivery/partners/" + rahul.id(), admin, Map.of("phone", newPhone(), "terms", terms));
        assertThat(get("/delivery/me", rahul.token()).status()).as("signed out by the new number").isEqualTo(401);
    }

    @Test
    void onlyActivePartnersWithAValidLicenceWork() {
        String zone = place().zone();
        Map<String, Object> expired = terms(zone);
        expired.put("licenceExpiresOn", "2020-01-01");
        assertThat(duty(rider(expired), true).code()).isEqualTo("LICENCE_EXPIRED");

        Rider rahul = riderOnDuty(zone);
        assertThat(post("/admin/delivery/partners/" + rahul.id() + "/deactivate", admin, null).text("/status")).isEqualTo("INACTIVE");
        assertThat(get("/delivery/me", rahul.token()).code()).isEqualTo("NOT_A_PARTNER");
        assertThat(get("/admin/delivery/partners/" + rahul.id(), admin).body().get("onDuty").asBoolean()).isFalse();
        post("/admin/delivery/partners/" + rahul.id() + "/activate", admin, null);
        assertThat(duty(rahul, true).body().get("onDuty").asBoolean()).isTrue();
    }

    @Test
    void theLicenceIsNeverPublic() throws Exception {
        Rider rahul = rider(terms(place().zone()));
        String path = "/admin/delivery/partners/" + rahul.id() + "/licence-document";
        assertThat(get(path, admin).status()).isEqualTo(404);
        assertThat(upload(HttpMethod.PUT, path, admin, picture(), null, null).body().get("hasLicenceDocument").asBoolean()).isTrue();
        MockHttpServletResponse document = mvc.perform(MockMvcRequestBuilders.get("/api/v1" + path).header("Authorization", "Bearer " + admin))
                .andReturn().getResponse();
        assertThat(document.getContentType()).isEqualTo("image/jpeg");
        assertThat(document.getHeader("Cache-Control")).contains("no-store");
        String key = jdbc.queryForObject("select licence_document_key from delivery_partners where id = ?::uuid", String.class, rahul.id());
        assertThat(key).startsWith("private/");
        for (String token : List.of(admin, rahul.token())) {
            assertThat(mvc.perform(MockMvcRequestBuilders.get("/media/" + key + "/large.jpg").header("Authorization", "Bearer " + token))
                    .andReturn().getResponse().getStatus()).isEqualTo(403);
        }
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where action = 'LICENCE_DOCUMENT_VIEWED' and entity_id = ?", Integer.class,
                rahul.id())).isEqualTo(1);

        Reply photo = upload(HttpMethod.PUT, "/admin/delivery/partners/" + rahul.id() + "/photo", admin, picture(), null, null);
        assertThat(mvc.perform(MockMvcRequestBuilders.get(photo.text("/photo/url"))).andReturn().getResponse().getStatus()).isEqualTo(200);
    }
}
