package com.supermarket.platform.dispatch.application;

import com.supermarket.platform.auth.application.AuthProperties;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * The four digits a customer says at the door. They follow from the assignment and a secret, so they can be shown again at any
 * time without being stored, and a new partner means a new code.
 */
@Component
class DeliveryCodes {

    private final SecretKeySpec key;

    DeliveryCodes(AuthProperties properties) {
        this.key = new SecretKeySpec(properties.otp().secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    String of(UUID assignmentId) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            byte[] hash = mac.doFinal(("delivery:" + assignmentId).getBytes(StandardCharsets.UTF_8));
            return "%04d".formatted(Math.floorMod(ByteBuffer.wrap(hash).getLong(), 10_000L));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    boolean matches(UUID assignmentId, String code) {
        return MessageDigest.isEqual(of(assignmentId).getBytes(StandardCharsets.UTF_8), code.getBytes(StandardCharsets.UTF_8));
    }
}
