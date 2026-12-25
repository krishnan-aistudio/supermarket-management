package com.supermarket.platform.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.SignedJWT;
import com.supermarket.platform.notification.application.PushSender.Result;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.util.Base64;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

/** Checks our side of Firebase's API, as its documentation describes it. */
class FcmPushSenderTest {

    private static final String SEND = "https://fcm.googleapis.com/v1/projects/nila-shop/messages:send";

    private final JsonMapper json = JsonMapper.builder().build();
    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

    @Test
    void signsInOnceAndSends() throws Exception {
        KeyPair keys = keys();
        server.expect(requestTo("https://oauth2.example/token")).andExpect(request -> {
            String form = URLDecoder.decode(((MockClientHttpRequest) request).getBodyAsString(), StandardCharsets.UTF_8);
            assertThat(form).contains("grant_type=urn:ietf:params:oauth:grant-type:jwt-bearer");
            try {
                SignedJWT assertion = SignedJWT.parse(form.substring(form.indexOf("assertion=") + 10));
                assertThat(assertion.verify(new RSASSAVerifier((RSAPublicKey) keys.getPublic()))).isTrue();
                assertThat(assertion.getJWTClaimsSet().getIssuer()).isEqualTo("push@nila-shop.example");
                assertThat(assertion.getJWTClaimsSet().getStringClaim("scope")).endsWith("firebase.messaging");
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        }).andRespond(withSuccess("{\"access_token\": \"ya29\", \"expires_in\": 3599}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(SEND)).andExpect(header("Authorization", "Bearer ya29")).andExpect(content().json("""
                {"message": {"fid": "phone-1", "notification": {"title": "Order 7", "body": "On its way"}, "data": {"orderId": "7"},
                  "android": {"priority": "HIGH", "notification": {"channel_id": "orders"}}}}"""))
                .andRespond(withSuccess("{\"name\": \"x\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(SEND)).andRespond(withResourceNotFound());

        var sender = new FcmPushSender(builder, new FcmPushSender.Settings("https://fcm.googleapis.com", account(keys)), json, Clock.systemUTC());
        assertThat(sender.send("phone-1", "orders", "Order 7", "On its way", Map.of("orderId", "7"))).isEqualTo(Result.SENT);
        assertThat(sender.send("phone-2", "orders", "Order 7", "On its way", Map.of())).isEqualTo(Result.GONE);
        server.verify();
    }

    @Test
    void refusesToStartWithoutAnAccount() {
        assertThatThrownBy(() -> new FcmPushSender(builder, new FcmPushSender.Settings("https://x", ""), json, Clock.systemUTC()))
                .hasMessageContaining("FCM_SERVICE_ACCOUNT");
    }

    private static KeyPair keys() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    private String account(KeyPair keys) {
        String pem = "-----BEGIN PRIVATE KEY-----\n" + Base64.getMimeEncoder().encodeToString(keys.getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----\n";
        return Base64.getEncoder().encodeToString(json.writeValueAsBytes(Map.of("project_id", "nila-shop", "client_email", "push@nila-shop.example",
                "token_uri", "https://oauth2.example/token", "private_key", pem)));
    }
}
