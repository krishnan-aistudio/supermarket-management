package com.supermarket.platform.auth.application;

import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.common.ratelimit.RateLimiter;
import com.supermarket.platform.common.web.ClientInfo;
import com.supermarket.platform.notification.DeliveryException;
import com.supermarket.platform.notification.OtpEmailSender;
import com.supermarket.platform.notification.OtpSmsSender;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** Issues and checks one-time codes. Codes live only in Redis, hashed, and disappear when used or expired. */
@Service
public class OtpService {

    public enum Purpose {
        SIGN_IN, SECOND_FACTOR, PASSWORD_RESET, EMAIL_VERIFICATION
    }

    /** What the client needs to show its "enter the code" screen. */
    public record Challenge(UUID challengeId, Instant expiresAt, long resendAfterSeconds) {
    }

    /** @param payload whatever the caller stored when it asked for the code */
    public record Verified(Purpose purpose, String destination, String payload) {
    }

    private static final Logger log = LoggerFactory.getLogger(OtpService.class);

    /**
     * Compares and counts in one atomic step, so guesses sent in parallel cannot get past the attempt limit.
     * A right code, or one wrong guess too many, deletes the challenge.
     */
    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> VERIFY = new DefaultRedisScript<>("""
            local c = redis.call('HMGET', KEYS[1], 'mac', 'purpose', 'destination', 'payload')
            if not c[1] or not string.find(ARGV[2], '|' .. c[2] .. '|', 1, true) then return {'MISSING'} end
            if c[1] == ARGV[1] then
              redis.call('DEL', KEYS[1])
              return {'OK', c[2], c[3], c[4]}
            end
            if redis.call('HINCRBY', KEYS[1], 'attempts', 1) >= tonumber(ARGV[3]) then
              redis.call('DEL', KEYS[1])
              return {'LOCKED'}
            end
            return {'WRONG'}
            """, List.class);

    private final StringRedisTemplate redis;
    private final RateLimiter rateLimiter;
    private final OtpSmsSender sms;
    private final OtpEmailSender email;
    private final AuthProperties.Otp settings;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    OtpService(StringRedisTemplate redis, RateLimiter rateLimiter, OtpSmsSender sms, OtpEmailSender email,
               AuthProperties properties, Clock clock) {
        this.redis = redis;
        this.rateLimiter = rateLimiter;
        this.sms = sms;
        this.email = email;
        this.settings = properties.otp();
        this.clock = clock;
    }

    /**
     * Sends a code by email for {@link Purpose#EMAIL_VERIFICATION} and by SMS for everything else.
     *
     * @param payload returned when the code is verified; built only once the rate limits have passed, as it may be costly
     */
    public Challenge send(Purpose purpose, String destination, Supplier<String> payload) {
        rateLimiter.check("otp:ip:" + ClientInfo.current().ipAddress(), settings.maxPerIpPerHour(), Duration.ofHours(1));
        rateLimiter.check("otp:resend:" + purpose + ":" + destination, 1, settings.resendAfter());
        rateLimiter.check("otp:hour:" + destination, settings.maxPerDestinationPerHour(), Duration.ofHours(1));

        UUID id = UUID.randomUUID();
        String code = "%06d".formatted(random.nextInt(1_000_000));
        String key = key(id);
        redis.opsForHash().putAll(key, Map.of(
                "mac", mac(id, code), "purpose", purpose.name(), "destination", destination, "payload", payload.get()));
        redis.expire(key, settings.ttl());
        try {
            if (purpose == Purpose.EMAIL_VERIFICATION) {
                email.send(destination, code);
            } else {
                sms.send(destination, code);
            }
        } catch (DeliveryException e) {
            redis.delete(key);
            log.error("Could not deliver a {} code", purpose, e);
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "OTP_DELIVERY_FAILED",
                    "We could not send the code. Please try again shortly.");
        }
        return new Challenge(id, clock.instant().plus(settings.ttl()), settings.resendAfter().toSeconds());
    }

    /** Accepts a code once. A challenge made for a purpose not listed here is treated as if it did not exist. */
    public Verified verify(UUID challengeId, String code, Purpose... accepted) {
        StringBuilder purposes = new StringBuilder("|");
        for (Purpose purpose : accepted) {
            purposes.append(purpose.name()).append('|');
        }
        List<?> result = redis.execute(VERIFY, List.of(key(challengeId)),
                mac(challengeId, code), purposes.toString(), String.valueOf(settings.maxAttempts()));
        return switch ((String) result.getFirst()) {
            case "OK" -> new Verified(Purpose.valueOf((String) result.get(1)), (String) result.get(2), (String) result.get(3));
            case "WRONG" -> throw ApiException.badRequest("OTP_INCORRECT", "That code is not correct.");
            case "LOCKED" -> throw ApiException.badRequest("OTP_LOCKED", "Too many wrong codes. Ask for a new one.");
            default -> throw ApiException.badRequest("OTP_EXPIRED", "This code has expired. Ask for a new one.");
        };
    }

    private static String key(UUID id) {
        return "otp:challenge:" + id;
    }

    private String mac(UUID id, String code) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(settings.secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal((id + ":" + code).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
