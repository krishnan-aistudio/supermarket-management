package com.supermarket.platform.notification;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.supermarket.platform.notification.application.PushSender;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Sends through Firebase Cloud Messaging, signed in as a Google service account. */
@Component
@ConditionalOnProperty(name = "app.push.provider", havingValue = "fcm")
class FcmPushSender implements PushSender {

    /** @param serviceAccount the key file from the Firebase console, in Base64 so that it fits on one line */
    @ConfigurationProperties("app.push.fcm")
    record Settings(@DefaultValue("https://fcm.googleapis.com") String baseUrl, String serviceAccount) {
    }

    private static final String SCOPE = "https://www.googleapis.com/auth/firebase.messaging";
    private static final String GRANT = "urn:ietf:params:oauth:grant-type:jwt-bearer";

    private final RestClient client;
    private final Clock clock;
    private final String messagesUrl;
    private final String email;
    private final String tokenUrl;
    private final PrivateKey key;
    private String accessToken;
    private Instant renewAt = Instant.EPOCH;

    FcmPushSender(RestClient.Builder builder, Settings settings, ObjectMapper json, Clock clock) {
        Assert.hasText(settings.serviceAccount(), "FCM_SERVICE_ACCOUNT must be set when PUSH_PROVIDER is fcm");
        JsonNode account = json.readTree(Base64.getMimeDecoder().decode(settings.serviceAccount()));
        this.client = builder.build();
        this.clock = clock;
        this.messagesUrl = settings.baseUrl() + "/v1/projects/" + account.path("project_id").asString() + "/messages:send";
        this.email = account.path("client_email").asString();
        this.tokenUrl = account.path("token_uri").asString();
        this.key = privateKey(account.path("private_key").asString());
    }

    @Override
    public Result send(String installationId, String channel, String title, String body, Map<String, String> data) {
        var message = Map.of("message", Map.of(
                "fid", installationId,
                "notification", Map.of("title", title, "body", body),
                "data", data,
                "android", Map.of("priority", "HIGH", "ttl", "900s", "notification", Map.of("channel_id", channel))));
        try {
            client.post().uri(messagesUrl).headers(headers -> headers.setBearerAuth(accessToken()))
                    .contentType(MediaType.APPLICATION_JSON).body(message).retrieve().toBodilessEntity();
            return Result.SENT;
        } catch (HttpClientErrorException.NotFound e) {
            return Result.GONE;
        }
    }

    private synchronized String accessToken() {
        Instant now = clock.instant();
        if (!now.isBefore(renewAt)) {
            var form = new LinkedMultiValueMap<String, String>();
            form.add("grant_type", GRANT);
            form.add("assertion", assertion(now));
            JsonNode reply = client.post().uri(tokenUrl).contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
                    .retrieve().body(JsonNode.class);
            accessToken = reply.path("access_token").asString();
            renewAt = now.plusSeconds(reply.path("expires_in").asLong() - 120);
        }
        return accessToken;
    }

    private String assertion(Instant now) {
        var claims = new JWTClaimsSet.Builder().issuer(email).audience(tokenUrl).claim("scope", SCOPE)
                .issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(3600))).build();
        try {
            var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
            jwt.sign(new RSASSASigner(key));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private static PrivateKey privateKey(String pem) {
        try {
            byte[] bytes = Base64.getMimeDecoder().decode(pem.replaceAll("-----[A-Z ]+-----", ""));
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(bytes));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("The key in FCM_SERVICE_ACCOUNT cannot be read", e);
        }
    }
}
