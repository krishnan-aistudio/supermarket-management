package com.supermarket.platform.notification.api;

import com.supermarket.platform.common.web.CurrentUser;
import com.supermarket.platform.notification.application.NotificationService;
import com.supermarket.platform.notification.application.NotificationService.App;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Push messages")
@RestController
@RequestMapping("/api/v1/notifications")
class DeviceController {

    record DeviceRequest(@NotNull App app,
                         @Schema(description = "The Firebase installation id") @NotBlank @Size(max = 512) String installationId) {
    }

    private final NotificationService notifications;

    DeviceController(NotificationService notifications) {
        this.notifications = notifications;
    }

    @Operation(summary = "Send push messages to this phone", description = "Until this session ends. Send it again after each sign-in.")
    @PutMapping("/device")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void registerDevice(@Valid @RequestBody DeviceRequest request) {
        CurrentUser user = CurrentUser.get();
        notifications.registerDevice(user.id(), user.sessionId(), request.app(), request.installationId());
    }
}
