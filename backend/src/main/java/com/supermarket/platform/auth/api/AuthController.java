package com.supermarket.platform.auth.api;

import com.supermarket.platform.auth.api.AuthDtos.LoginRequest;
import com.supermarket.platform.auth.api.AuthDtos.LoginResponse;
import com.supermarket.platform.auth.api.AuthDtos.PhoneRequest;
import com.supermarket.platform.auth.api.AuthDtos.RefreshRequest;
import com.supermarket.platform.auth.api.AuthDtos.RegisterRequest;
import com.supermarket.platform.auth.api.AuthDtos.ResetPasswordRequest;
import com.supermarket.platform.auth.api.AuthDtos.TokenResponse;
import com.supermarket.platform.auth.api.AuthDtos.VerifyCodeRequest;
import com.supermarket.platform.auth.application.AuthService;
import com.supermarket.platform.auth.application.AuthService.SignInResult;
import com.supermarket.platform.auth.application.OtpService.Challenge;
import com.supermarket.platform.auth.application.SessionService;
import com.supermarket.platform.common.web.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Authentication")
@RestController
@RequestMapping("/api/v1/auth")
@SecurityRequirements
class AuthController {

    private final AuthService auth;
    private final SessionService sessions;

    AuthController(AuthService auth, SessionService sessions) {
        this.auth = auth;
        this.sessions = sessions;
    }

    @Operation(summary = "Register a customer", description = "Sends a code. The account is created when the code is verified.")
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Challenge register(@Valid @RequestBody RegisterRequest request) {
        return auth.register(request.phone(), request.fullName().trim(), request.email(), request.password());
    }

    @Operation(summary = "Send a sign-in code", description = "For customers and delivery partners. A new number becomes a customer account.")
    @PostMapping("/request-otp")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Challenge requestOtp(@Valid @RequestBody PhoneRequest request) {
        return auth.requestSignInCode(request.phone());
    }

    @Operation(summary = "Verify a code and sign in")
    @PostMapping("/verify-otp")
    TokenResponse verifyOtp(@Valid @RequestBody VerifyCodeRequest request) {
        SignInResult result = auth.verifySignInCode(request.challengeId(), request.code());
        return TokenResponse.of(result.tokens(), result.newAccount());
    }

    @Operation(summary = "Sign in with a password", description = "Administrators and store managers get a code as a second step.")
    @PostMapping("/login")
    LoginResponse login(@Valid @RequestBody LoginRequest request) {
        return LoginResponse.of(auth.login(request.identifier().trim(), request.password()));
    }

    @Operation(summary = "Exchange a refresh token", description = "Each refresh token works once. Store the new one.")
    @PostMapping("/refresh")
    TokenResponse refresh(@Valid @RequestBody RefreshRequest request) {
        return TokenResponse.of(sessions.refresh(request.refreshToken()), false);
    }

    @Operation(summary = "Sign out this device")
    @SecurityRequirement(name = "bearer")
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout() {
        sessions.logout(CurrentUser.get());
    }

    @Operation(summary = "Send a password reset code")
    @PostMapping("/password/forgot")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Challenge forgotPassword(@Valid @RequestBody PhoneRequest request) {
        return auth.requestPasswordReset(request.phone());
    }

    @Operation(summary = "Set a new password with a reset code", description = "Signs the user out everywhere.")
    @PostMapping("/password/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        auth.resetPassword(request.challengeId(), request.code(), request.newPassword());
    }
}
