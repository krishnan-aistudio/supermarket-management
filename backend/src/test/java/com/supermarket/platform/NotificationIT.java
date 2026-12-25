package com.supermarket.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

import com.supermarket.platform.notification.application.NotificationService;
import com.supermarket.platform.notification.application.NotificationService.Category;
import com.supermarket.platform.notification.application.PushJob;
import com.supermarket.platform.notification.application.PushSender;
import com.supermarket.platform.notification.application.PushSender.Result;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

class NotificationIT extends IntegrationTest {

    @MockitoBean
    private PushSender sender;
    @Autowired
    private NotificationService notifications;
    @Autowired
    private PushJob job;

    private record Phone(String token, UUID user, String installation) {
    }

    private Phone phone() {
        String number = newPhone();
        String token = signInWithOtp(number).text("/accessToken");
        String installation = "fid-" + UUID.randomUUID();
        assertThat(put("/notifications/device", token, Map.of("app", "CUSTOMER_ANDROID", "installationId", installation)).status()).isEqualTo(204);
        return new Phone(token, jdbc.queryForObject("select id from users where phone = ?", UUID.class, number), installation);
    }

    private String notifyAndSend(Phone phone) {
        notifications.notify(phone.user(), Category.ORDER, "Order 1", "On its way", Map.of("orderId", "1"));
        job.sendPending();
        return jdbc.queryForObject("select status from notifications where user_id = ? order by created_at desc limit 1", String.class, phone.user());
    }

    @Test
    void sendsToThePhoneWhereSomeoneIsSignedIn() {
        when(sender.send(any(), any(), any(), any(), any())).thenReturn(Result.SENT);
        Phone asha = phone();
        assertThat(notifyAndSend(asha)).isEqualTo("SENT");
        Mockito.verify(sender).send(eq(asha.installation()), eq("orders"), eq("Order 1"), eq("On its way"), eq(Map.of("orderId", "1")));
    }

    @Test
    void forgetsPhonesWithoutTheApp() {
        when(sender.send(any(), any(), any(), any(), any())).thenReturn(Result.GONE);
        Phone asha = phone();
        assertThat(notifyAndSend(asha)).isEqualTo("SKIPPED");
        assertThat(jdbc.queryForObject("select count(*) from device_tokens where installation_id = ?", Integer.class, asha.installation())).isZero();
    }

    @Test
    void aFailureIsNotTriedForever() {
        when(sender.send(any(), any(), any(), any(), any())).thenThrow(new IllegalStateException("Firebase is down"));
        assertThat(notifyAndSend(phone())).isEqualTo("FAILED");
    }

    @Test
    void signedOutPhonesStaySilent() {
        Phone asha = phone();
        jdbc.update("update auth_sessions set revoked_at = now() where user_id = ?", asha.user());
        assertThat(notifyAndSend(asha)).isEqualTo("SKIPPED");
        Mockito.verify(sender, never()).send(eq(asha.installation()), any(), any(), any(), any());
    }
}
