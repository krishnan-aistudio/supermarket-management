package com.supermarket.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.http.HttpMethod;

class AuthenticationIT extends IntegrationTest {

    @Test
    void registrationCreatesTheAccountOnlyAfterTheCodeIsVerified() {
        String phone = newPhone();
        Reply challenge = post("/auth/register", null, Map.of(
                "phone", phone.substring(3), "fullName", "Asha Nair", "email", "Asha." + phone.substring(1) + "@Example.com",
                "password", PASSWORD));
        assertThat(challenge.status()).isEqualTo(202);
        assertThat(countUsers(phone)).isZero();

        Reply tokens = verify(challenge, "/challengeId", lastCode(phone));
        assertThat(tokens.status()).isEqualTo(200);
        assertThat(tokens.body().at("/newAccount").asBoolean()).isTrue();

        Reply me = get("/users/me", tokens.text("/accessToken"));
        assertThat(me.text("/phone")).isEqualTo(phone);
        assertThat(me.text("/fullName")).isEqualTo("Asha Nair");
        assertThat(me.text("/email")).isEqualTo("asha." + phone.substring(1) + "@example.com");
        assertThat(me.body().at("/emailVerified").asBoolean()).isFalse();
        assertThat(me.body().at("/roles").toString()).isEqualTo("[\"CUSTOMER\"]");
        assertThat(get("/customers/me/profile", tokens.text("/accessToken")).text("/referralCode")).hasSize(8);

        assertThat(signInWithPassword(phone).status()).isEqualTo(200);
    }

    @Test
    void registeringAnExistingNumberSignsInButNeverReplacesItsPassword() {
        String phone = newPhone();
        createUser(phone, "CUSTOMER");
        Reply challenge = post("/auth/register", null,
                Map.of("phone", phone, "fullName", "Someone Else", "password", "another-password"));
        Reply tokens = verify(challenge, "/challengeId", lastCode(phone));

        assertThat(tokens.body().at("/newAccount").asBoolean()).isFalse();
        assertThat(tokens.text("/user/fullName")).isEqualTo("Test CUSTOMER");
        assertThat(post("/auth/login", null, Map.of("identifier", phone, "password", "another-password")).status()).isEqualTo(401);
        assertThat(signInWithPassword(phone).status()).isEqualTo(200);
    }

    @Test
    void rejectsInvalidInputWithFieldErrors() {
        Reply reply = post("/auth/register", null, Map.of("phone", "9876543210", "fullName", " ", "password", "short"));
        assertThat(reply.status()).isEqualTo(400);
        assertThat(reply.code()).isEqualTo("VALIDATION_FAILED");
        assertThat(reply.body().at("/errors").findValuesAsString("field")).containsExactlyInAnyOrder("fullName", "password");
        assertThat(reply.raw().getContentType()).startsWith("application/problem+json");

        assertThat(post("/auth/request-otp", null, Map.of("phone", "12345")).code()).isEqualTo("INVALID_PHONE");
        // A landline and a foreign mobile: neither may receive our SMS.
        assertThat(post("/auth/request-otp", null, Map.of("phone", "+914842345678")).code()).isEqualTo("INVALID_PHONE");
        assertThat(post("/auth/request-otp", null, Map.of("phone", "+447400123456")).code()).isEqualTo("INVALID_PHONE");
    }

    @Test
    void aCodeWorksOnce() {
        String phone = newPhone();
        Reply challenge = post("/auth/request-otp", null, Map.of("phone", phone));
        assertThat(verify(challenge, "/challengeId", lastCode(phone)).status()).isEqualTo(200);
        assertThat(verify(challenge, "/challengeId", lastCode(phone)).code()).isEqualTo("OTP_EXPIRED");
    }

    @Test
    void parallelGuessesCannotExceedTheAttemptLimit() throws Exception {
        String phone = newPhone();
        Reply challenge = post("/auth/request-otp", null, Map.of("phone", phone));
        List<String> outcomes = inParallel(20, () -> verify(challenge, "/challengeId", wrong(lastCode(phone))).code());

        assertThat(outcomes).filteredOn("OTP_INCORRECT"::equals).hasSize(4);
        assertThat(outcomes).filteredOn("OTP_LOCKED"::equals).hasSize(1);
        assertThat(verify(challenge, "/challengeId", lastCode(phone)).code()).isEqualTo("OTP_EXPIRED");
        assertThat(countUsers(phone)).isZero();
    }

    @Test
    void aResetCodeCannotBeUsedToSignIn() {
        String phone = newPhone();
        createUser(phone, "CUSTOMER");
        Reply challenge = post("/auth/password/forgot", null, Map.of("phone", phone));
        assertThat(verify(challenge, "/challengeId", lastCode(phone)).code()).isEqualTo("OTP_EXPIRED");
    }

    @Test
    void limitsHowManyCodesANumberCanReceive() throws Exception {
        String phone = newPhone();
        for (int i = 0; i < 5; i++) {
            assertThat(post("/auth/request-otp", null, Map.of("phone", phone)).status()).isEqualTo(202);
            Thread.sleep(5); // The resend wait is 1 ms in tests.
        }
        Reply blocked = post("/auth/request-otp", null, Map.of("phone", phone));
        assertThat(blocked.status()).isEqualTo(429);
        assertThat(blocked.code()).isEqualTo("RATE_LIMITED");
        assertThat(Integer.parseInt(blocked.raw().getHeader("Retry-After"))).isBetween(3500, 3600);
    }

    @Test
    void reportsAnSmsOutage() {
        sms.setFailing(true);
        Reply reply = post("/auth/request-otp", null, Map.of("phone", newPhone()));
        assertThat(reply.status()).isEqualTo(503);
        assertThat(reply.code()).isEqualTo("OTP_DELIVERY_FAILED");
    }

    @Test
    void failedPasswordsLookTheSameForKnownAndUnknownAccountsAndAreLimited() {
        String known = newPhone();
        createUser(known, "CUSTOMER");
        Reply wrongPassword = post("/auth/login", null, Map.of("identifier", known, "password", "nope-nope"));
        Reply unknownAccount = post("/auth/login", null, Map.of("identifier", newPhone(), "password", "nope-nope"));
        assertThat(wrongPassword.status()).isEqualTo(401);
        assertThat(wrongPassword.code()).isEqualTo(unknownAccount.code()).isEqualTo("INVALID_CREDENTIALS");
        assertThat(wrongPassword.text("/detail")).isEqualTo(unknownAccount.text("/detail"));

        for (int i = 0; i < 7; i++) {
            post("/auth/login", null, Map.of("identifier", known, "password", "nope-nope"));
        }
        assertThat(post("/auth/login", null, Map.of("identifier", known, "password", PASSWORD)).status()).isEqualTo(429);
        // The owner, on another connection, is not locked out by the attacker.
        assertThat(callFrom("10.9.9.9", HttpMethod.POST, "/auth/login", null,
                Map.of("identifier", known, "password", PASSWORD)).status()).isEqualTo(200);
    }

    @Test
    void administratorsNeedPasswordAndCode() {
        String phone = newPhone();
        createUser(phone, "ADMIN");

        Reply otpOnly = signInWithOtp(phone);
        assertThat(otpOnly.status()).isEqualTo(403);
        assertThat(otpOnly.code()).isEqualTo("PASSWORD_LOGIN_REQUIRED");

        Reply firstStep = post("/auth/login", null, Map.of("identifier", phone, "password", PASSWORD));
        assertThat(firstStep.text("/status")).isEqualTo("OTP_REQUIRED");
        assertThat(firstStep.body().has("tokens")).isFalse();
        assertThat(verify(firstStep, "/challenge/challengeId", lastCode(phone)).status()).isEqualTo(200);
    }

    @Test
    void deliveryPartnersSignInWithOtp() {
        String phone = newPhone();
        createUser(phone, "DELIVERY_PARTNER");
        assertThat(signInWithOtp(phone).body().at("/user/permissions").toString()).isEqualTo("[\"delivery:perform\"]");
    }

    @Test
    void refreshRotatesTokensAndReuseOfAnOldOneEndsTheSession() {
        Reply first = signInWithOtp(newPhone());
        Reply second = refresh(first);
        assertThat(second.status()).isEqualTo(200);
        assertThat(second.text("/refreshToken")).isNotEqualTo(first.text("/refreshToken"));

        // Within the grace period this is a lost reply, not a theft.
        assertThat(refresh(first).status()).isEqualTo(200);

        jdbc.update("update refresh_tokens set used_at = used_at - interval '1 minute' where used_at is not null");
        assertThat(refresh(first).code()).isEqualTo("SESSION_ENDED");
        assertThat(refresh(second).code()).isEqualTo("SESSION_ENDED");
        assertThat(get("/users/me", second.text("/accessToken")).status()).isEqualTo(401);
    }

    @Test
    void simultaneousRefreshesAllSucceed() throws Exception {
        Reply tokens = signInWithOtp(newPhone());
        assertThat(inParallel(8, () -> refresh(tokens).status())).containsOnly(200);
    }

    @Test
    void customerSessionsSlideButStaffSessionsDoNot() {
        Reply customer = signInWithOtp(newPhone());
        Reply cashier = signInStaff("CASHIER");
        jdbc.update("update auth_sessions set expires_at = now() + interval '1 hour'");

        var inTwoHours = Instant.now().plus(Duration.ofHours(2));
        assertThat(Instant.parse(refresh(customer).text("/sessionExpiresAt"))).isAfter(inTwoHours);
        assertThat(Instant.parse(refresh(cashier).text("/sessionExpiresAt"))).isBefore(inTwoHours);
    }

    @Test
    void logoutTakesEffectAtOnce() {
        Reply tokens = signInWithOtp(newPhone());
        assertThat(post("/auth/logout", tokens.text("/accessToken"), null).status()).isEqualTo(204);
        assertThat(get("/users/me", tokens.text("/accessToken")).status()).isEqualTo(401);
        assertThat(refresh(tokens).code()).isEqualTo("SESSION_ENDED");
    }

    @Test
    void missingAndForgedTokensGetTheStandardError() {
        for (String token : new String[] {null, "not-a-token", forgedToken()}) {
            Reply reply = get("/users/me", token);
            assertThat(reply.status()).isEqualTo(401);
            assertThat(reply.code()).isEqualTo("UNAUTHENTICATED");
            assertThat(reply.text("/requestId")).isEqualTo(reply.raw().getHeader("X-Request-Id")).isNotBlank();
        }
    }

    @Test
    void passwordResetSignsOutEveryDevice() {
        String phone = newPhone();
        Reply device = signInWithOtp(phone);
        Reply challenge = post("/auth/password/forgot", null, Map.of("phone", phone));
        assertThat(post("/auth/password/reset", null, Map.of("challengeId", challenge.text("/challengeId"),
                "code", lastCode(phone), "newPassword", PASSWORD)).status()).isEqualTo(204);

        assertThat(get("/users/me", device.text("/accessToken")).status()).isEqualTo(401);
        assertThat(signInWithPassword(phone).status()).isEqualTo(200);
    }

    @Test
    void passwordChangeNeedsTheOldOneAndKeepsOnlyThisDevice() {
        String phone = newPhone();
        createUser(phone, "CUSTOMER");
        String here = signInWithPassword(phone).text("/accessToken");
        String elsewhere = signInWithPassword(phone).text("/accessToken");

        assertThat(put("/users/me/password", here, Map.of("currentPassword", "wrong-one", "newPassword", "brand-new-pass")).code())
                .isEqualTo("CURRENT_PASSWORD_INCORRECT");
        assertThat(put("/users/me/password", here, Map.of("currentPassword", PASSWORD, "newPassword", "brand-new-pass")).status())
                .isEqualTo(204);
        assertThat(get("/users/me", here).status()).isEqualTo(200);
        assertThat(get("/users/me", elsewhere).status()).isEqualTo(401);
    }

    @Test
    void emailWorksForLoginOnlyOnceVerifiedAndBelongsToOneAccount() {
        String phone = newPhone();
        String address = "shopper" + phone.substring(1) + "@example.com";
        createUser(phone, "CUSTOMER");
        String token = signInWithPassword(phone).text("/accessToken");
        var login = Map.of("identifier", address, "password", PASSWORD);
        assertThat(post("/auth/login", null, login).status()).isEqualTo(401);

        assertThat(verifyEmail(token, address).body().at("/emailVerified").asBoolean()).isTrue();
        assertThat(post("/auth/login", null, login).status()).isEqualTo(200);

        Mockito.clearInvocations(email);
        assertThat(verifyEmail(customerToken(), address).code()).isEqualTo("EMAIL_IN_USE");
    }

    @Test
    void oneUsersEmailCodeIsUselessToAnother() {
        String address = "x" + newPhone().substring(1) + "@example.com";
        Reply challenge = post("/users/me/email", customerToken(), Map.of("email", address));
        var code = ArgumentCaptor.forClass(String.class);
        Mockito.verify(email).send(eq(address), code.capture());
        assertThat(post("/users/me/email/verify", customerToken(),
                Map.of("challengeId", challenge.text("/challengeId"), "code", code.getValue())).code()).isEqualTo("OTP_EXPIRED");
    }

    private Reply verifyEmail(String token, String address) {
        Reply challenge = post("/users/me/email", token, Map.of("email", address));
        var code = ArgumentCaptor.forClass(String.class);
        Mockito.verify(email).send(eq(address), code.capture());
        return post("/users/me/email/verify", token,
                Map.of("challengeId", challenge.text("/challengeId"), "code", code.getValue()));
    }

    private Reply refresh(Reply tokens) {
        return post("/auth/refresh", null, Map.of("refreshToken", tokens.text("/refreshToken")));
    }

    /** A real token whose payload was edited: the signature no longer matches. */
    private String forgedToken() {
        String[] parts = customerToken().split("\\.");
        var decoder = Base64.getUrlDecoder();
        String payload = new String(decoder.decode(parts[1])).replace("shop:use", "staff:manage");
        return parts[0] + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes()) + "." + parts[2];
    }

    private long countUsers(String phone) {
        return jdbc.queryForObject("select count(*) from users where phone = ?", Long.class, phone);
    }

    private static <T> List<T> inParallel(int times, Callable<T> task) throws Exception {
        try (var pool = Executors.newFixedThreadPool(times)) {
            var results = new ArrayList<T>();
            for (Future<T> future : pool.invokeAll(Collections.nCopies(times, task))) {
                results.add(future.get());
            }
            return results;
        }
    }
}
