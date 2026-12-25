package com.supermarket.platform.auth.api;

import com.supermarket.platform.auth.api.AuthDtos.ChangePasswordRequest;
import com.supermarket.platform.auth.api.AuthDtos.EmailRequest;
import com.supermarket.platform.auth.api.AuthDtos.VerifyCodeRequest;
import com.supermarket.platform.auth.application.AuthService;
import com.supermarket.platform.auth.application.OtpService.Challenge;
import com.supermarket.platform.common.web.CurrentUser;
import com.supermarket.platform.user.api.UserResponse;
import com.supermarket.platform.user.application.AccountService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "My account")
@RestController
@RequestMapping("/api/v1/users/me")
class MeController {

    record UpdateProfileRequest(@NotBlank @Size(max = 120) String fullName) {
    }

    private final AccountService accounts;
    private final AuthService auth;

    MeController(AccountService accounts, AuthService auth) {
        this.accounts = accounts;
        this.auth = auth;
    }

    @GetMapping
    UserResponse get() {
        return UserResponse.of(accounts.get(CurrentUser.get().id()));
    }

    @PatchMapping
    UserResponse update(@Valid @RequestBody UpdateProfileRequest request) {
        return UserResponse.of(accounts.rename(CurrentUser.get().id(), request.fullName().trim()));
    }

    @Operation(summary = "Add or change my email", description = "Sends a code to the new address. The old one stays until the code is verified.")
    @PostMapping("/email")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Challenge changeEmail(@Valid @RequestBody EmailRequest request) {
        return auth.requestEmailVerification(CurrentUser.get(), request.email());
    }

    @Operation(summary = "Verify my email")
    @PostMapping("/email/verify")
    UserResponse verifyEmail(@Valid @RequestBody VerifyCodeRequest request) {
        return UserResponse.of(auth.verifyEmail(CurrentUser.get(), request.challengeId(), request.code()));
    }

    @Operation(summary = "Change my password", description = "Signs out my other devices.")
    @PutMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        auth.changePassword(CurrentUser.get(), request.currentPassword(), request.newPassword());
    }
}
