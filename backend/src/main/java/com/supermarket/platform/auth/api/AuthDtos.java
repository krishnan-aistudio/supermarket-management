package com.supermarket.platform.auth.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.supermarket.platform.auth.application.AuthService.LoginResult;
import com.supermarket.platform.auth.application.OtpService.Challenge;
import com.supermarket.platform.auth.application.SessionService.Tokens;
import com.supermarket.platform.common.validation.ValidPassword;
import com.supermarket.platform.user.api.UserResponse;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

final class AuthDtos {

    private AuthDtos() {
    }

    record RegisterRequest(
            @NotBlank @Size(max = 20) @Schema(example = "9876543210") String phone,
            @NotBlank @Size(max = 120) String fullName,
            @Email @Size(max = 254) String email,
            @ValidPassword String password) {
    }

    record PhoneRequest(@NotBlank @Size(max = 20) @Schema(example = "9876543210") String phone) {
    }

    record VerifyCodeRequest(
            @NotNull UUID challengeId,
            @NotNull @Pattern(regexp = "[0-9]{6}", message = "must be 6 digits") String code) {
    }

    record LoginRequest(
            @NotBlank @Size(max = 254) @Schema(description = "Mobile number or verified email") String identifier,
            @NotBlank @Size(max = 200) String password) {
    }

    record RefreshRequest(@NotBlank @Size(max = 100) String refreshToken) {
    }

    record ResetPasswordRequest(
            @NotNull UUID challengeId,
            @NotNull @Pattern(regexp = "[0-9]{6}", message = "must be 6 digits") String code,
            @NotNull @ValidPassword String newPassword) {
    }

    record ChangePasswordRequest(
            @NotBlank @Size(max = 200) String currentPassword,
            @NotNull @ValidPassword String newPassword) {
    }

    record EmailRequest(@NotBlank @Email @Size(max = 254) String email) {
    }

    record TokenResponse(String accessToken, String tokenType, Instant accessTokenExpiresAt,
                         String refreshToken, Instant sessionExpiresAt, boolean newAccount, UserResponse user) {

        static TokenResponse of(Tokens tokens, boolean newAccount) {
            return new TokenResponse(tokens.accessToken(), "Bearer", tokens.accessTokenExpiresAt(),
                    tokens.refreshToken(), tokens.sessionExpiresAt(), newAccount, UserResponse.of(tokens.user()));
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(description = "SIGNED_IN carries tokens. OTP_REQUIRED carries a challenge to pass to /auth/verify-otp.")
    record LoginResponse(Status status, @Nullable TokenResponse tokens, @Nullable Challenge challenge) {

        enum Status { SIGNED_IN, OTP_REQUIRED }

        static LoginResponse of(LoginResult result) {
            return result.tokens() == null
                    ? new LoginResponse(Status.OTP_REQUIRED, null, result.challenge())
                    : new LoginResponse(Status.SIGNED_IN, TokenResponse.of(result.tokens(), false), null);
        }
    }
}
