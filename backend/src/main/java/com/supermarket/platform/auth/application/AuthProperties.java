package com.supermarket.platform.auth.application;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("app.auth")
public record AuthProperties(@Valid @NotNull Jwt jwt, @Valid @DefaultValue Session session, @Valid @NotNull Otp otp) {

    /** HS256 needs a key of at least 32 bytes. */
    public record Jwt(@NotBlank @Size(min = 32) String secret,
                      @DefaultValue("supermarket-platform") String issuer,
                      @DefaultValue("15m") Duration accessTokenTtl) {
    }

    /**
     * Customers and delivery partners stay signed in while they keep using the app.
     * Back-office staff must sign in again after {@code backOfficeTtl}, however active they are.
     *
     * @param reuseGrace a phone on a bad network can lose the reply to a refresh and retry with the same token;
     *                   within this window that is allowed, after it the token is treated as stolen
     */
    public record Session(@DefaultValue("30d") Duration slidingTtl,
                          @DefaultValue("12h") Duration backOfficeTtl,
                          @DefaultValue("20s") Duration reuseGrace) {
    }

    /**
     * @param secret          keys the stored code hashes, so a Redis dump does not reveal live codes
     * @param maxPerIpPerHour kept generous, because mobile networks put many customers behind one address
     */
    public record Otp(@NotBlank @Size(min = 32) String secret,
                      @DefaultValue("5m") Duration ttl,
                      @DefaultValue("5") @Min(3) @Max(10) int maxAttempts,
                      @DefaultValue("30s") Duration resendAfter,
                      @DefaultValue("5") int maxPerDestinationPerHour,
                      @DefaultValue("100") int maxPerIpPerHour) {
    }
}
