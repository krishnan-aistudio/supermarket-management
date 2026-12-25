package com.supermarket.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

class StaffIT extends IntegrationTest {

    @Test
    void newStaffSetTheirOwnPasswordAndSignIn() {
        String phone = newPhone();
        Reply created = createStaff(adminToken(), phone, "CASHIER");
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.body().at("/passwordSet").asBoolean()).isFalse();

        Reply challenge = post("/auth/password/forgot", null, Map.of("phone", phone));
        post("/auth/password/reset", null, Map.of("challengeId", challenge.text("/challengeId"),
                "code", lastCode(phone), "newPassword", PASSWORD));
        assertThat(signInWithPassword(phone).body().at("/user/permissions").toString()).contains("pos:sell");
    }

    @Test
    void onlyPeopleWithThePermissionCanManageStaff() {
        for (String token : List.of(customerToken(), signInStaff("CASHIER").text("/accessToken"))) {
            Reply reply = get("/admin/staff", token);
            assertThat(reply.status()).isEqualTo(403);
            assertThat(reply.code()).isEqualTo("ACCESS_DENIED");
            assertThat(createStaff(token, newPhone(), "CASHIER").status()).isEqualTo(403);
        }
        assertThat(get("/admin/staff", null).status()).isEqualTo(401);
    }

    @Test
    void managersCannotCreateOrTouchAdministrators() {
        String manager = signInStaff("STORE_MANAGER").text("/accessToken");
        String adminId = createUser(newPhone(), "ADMIN").toString();

        assertThat(createStaff(manager, newPhone(), "ADMIN").code()).isEqualTo("ROLE_ABOVE_YOURS");
        assertThat(post("/admin/staff/" + adminId + "/deactivate", manager, null).code()).isEqualTo("ROLE_ABOVE_YOURS");
        assertThat(call(HttpMethod.PATCH, "/admin/staff/" + adminId, manager, Map.of("phone", newPhone())).code())
                .isEqualTo("ROLE_ABOVE_YOURS");
        assertThat(createStaff(manager, newPhone(), "PACKING_STAFF").status()).isEqualTo(201);
    }

    @Test
    void nobodyCanChangeTheirOwnAccess() {
        Reply admin = signInStaff("ADMIN");
        assertThat(put("/admin/staff/" + admin.text("/user/id") + "/roles", admin.text("/accessToken"),
                Map.of("roles", List.of("CASHIER"))).code()).isEqualTo("CANNOT_MANAGE_SELF");
    }

    @Test
    void deactivationAndRoleChangesSignThePersonOutAtOnce() {
        String admin = adminToken();
        String phone = newPhone();
        String id = createUser(phone, "INVENTORY_STAFF").toString();

        String before = signInWithPassword(phone).text("/accessToken");
        assertThat(put("/admin/staff/" + id + "/roles", admin, Map.of("roles", List.of("PACKING_STAFF"))).status()).isEqualTo(200);
        assertThat(get("/users/me", before).status()).isEqualTo(401);

        Reply after = signInWithPassword(phone);
        assertThat(after.body().at("/user/roles").toString()).isEqualTo("[\"PACKING_STAFF\"]");
        assertThat(post("/admin/staff/" + id + "/deactivate", admin, null).text("/status")).isEqualTo("DISABLED");
        assertThat(get("/users/me", after.text("/accessToken")).status()).isEqualTo(401);
        assertThat(post("/auth/login", null, Map.of("identifier", phone, "password", PASSWORD)).code()).isEqualTo("ACCOUNT_DISABLED");
    }

    @Test
    void aCustomerCanBecomeStaffAndLosesOtpOnlySignIn() {
        String phone = newPhone();
        String customer = signInWithOtp(phone).text("/accessToken");
        Reply created = createStaff(adminToken(), phone, "CASHIER");
        assertThat(created.body().at("/roles").toString()).isEqualTo("[\"CASHIER\",\"CUSTOMER\"]");
        assertThat(get("/users/me", customer).status()).isEqualTo(401);
        assertThat(signInWithOtp(phone).code()).isEqualTo("PASSWORD_LOGIN_REQUIRED");
    }

    @Test
    void listsFiltersAndTreatsWildcardsAsText() {
        String admin = adminToken();
        String phone = newPhone();
        call(HttpMethod.POST, "/admin/staff", admin,
                Map.of("phone", phone, "fullName", "Zed_" + phone, "roles", List.of("DELIVERY_PARTNER")));

        assertThat(get("/admin/staff?role=DELIVERY_PARTNER&status=ACTIVE&search=zed_%2B" + phone.substring(1), admin)
                .text("/totalItems")).isEqualTo("1");
        assertThat(get("/admin/staff?role=CASHIER&search=" + phone.substring(1), admin).text("/totalItems")).isEqualTo("0");
        assertThat(get("/admin/staff?search=%25%25%25", admin).text("/totalItems")).isEqualTo("0");
        assertThat(get("/admin/staff?size=1", admin).body().at("/items")).hasSize(1);
        assertThat(get("/admin/staff?role=CUSTOMER", admin).text("/totalItems")).isEqualTo("0");
    }

    @Test
    void rejectsUnknownRolesAndDuplicatePhones() {
        String admin = adminToken();
        String phone = newPhone();
        assertThat(createStaff(admin, phone, "WIZARD").code()).isEqualTo("UNKNOWN_ROLE");
        assertThat(createStaff(admin, phone, "CUSTOMER").code()).isEqualTo("UNKNOWN_ROLE");
        assertThat(createStaff(admin, phone, "CASHIER").status()).isEqualTo(201);
        assertThat(createStaff(admin, phone, "CASHIER").code()).isEqualTo("PHONE_IN_USE");
    }

    @Test
    void recordsWhoDidWhatAndOnlyAdministratorsCanReadIt() {
        Reply admin = signInStaff("ADMIN");
        String staffId = createStaff(admin.text("/accessToken"), newPhone(), "CASHIER").text("/id");

        Reply trail = get("/admin/audit-logs?action=STAFF_CREATED&entityId=" + staffId, admin.text("/accessToken"));
        assertThat(trail.text("/totalItems")).isEqualTo("1");
        assertThat(trail.text("/items/0/actorUserId")).isEqualTo(admin.text("/user/id"));
        assertThat(trail.text("/items/0/ipAddress")).isEqualTo("10.0.0.1");
        assertThat(trail.text("/items/0/details/roles/0")).isEqualTo("CASHIER");

        String manager = signInStaff("STORE_MANAGER").text("/accessToken");
        assertThat(get("/admin/audit-logs", manager).status()).isEqualTo(403);
    }

    private Reply createStaff(String token, String phone, String role) {
        return post("/admin/staff", token, Map.of("phone", phone, "fullName", "New Person", "roles", List.of(role)));
    }
}
