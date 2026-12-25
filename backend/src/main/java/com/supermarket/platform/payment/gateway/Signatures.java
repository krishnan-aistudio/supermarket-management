package com.supermarket.platform.payment.gateway;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** HMAC-SHA256, written as hexadecimal. */
final class Signatures {

    private Signatures() {
    }

    static String sign(byte[] message, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(message));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Takes equally long whether the first or the last character is wrong, so a signature cannot be guessed bit by bit. */
    static boolean matches(byte[] message, String secret, String signature) {
        return signature != null && MessageDigest.isEqual(sign(message, secret).getBytes(StandardCharsets.UTF_8),
                signature.getBytes(StandardCharsets.UTF_8));
    }

    static byte[] payment(String gatewayOrderId, String paymentId) {
        return (gatewayOrderId + "|" + paymentId).getBytes(StandardCharsets.UTF_8);
    }
}
