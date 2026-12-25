package com.supermarket.platform.notification;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Sends codes through MSG91's OTP API. India's DLT rules require an approved template,
 * which must contain the ##OTP## variable. We create and check the code ourselves; MSG91 only carries it.
 */
@Component
@ConditionalOnProperty(name = "app.sms.provider", havingValue = "msg91")
class Msg91OtpSmsSender implements OtpSmsSender {

    @ConfigurationProperties("app.sms.msg91")
    record Settings(@DefaultValue("https://control.msg91.com") String baseUrl, String authKey, String templateId) {
    }

    record Reply(String type, String message) {
    }

    private final RestClient client;
    private final Settings settings;

    Msg91OtpSmsSender(RestClient.Builder builder, Settings settings) {
        Assert.hasText(settings.authKey(), "MSG91_AUTH_KEY must be set when SMS_PROVIDER is msg91");
        Assert.hasText(settings.templateId(), "MSG91_OTP_TEMPLATE_ID must be set when SMS_PROVIDER is msg91");
        this.settings = settings;
        this.client = builder.baseUrl(settings.baseUrl()).defaultHeader("authkey", settings.authKey()).build();
    }

    @Override
    public void send(String phoneE164, String code) {
        Reply reply;
        try {
            reply = client.post()
                    .uri(uri -> uri.path("/api/v5/otp")
                            .queryParam("template_id", settings.templateId())
                            .queryParam("mobile", phoneE164.substring(1))
                            .queryParam("otp", code)
                            .build())
                    .retrieve()
                    .body(Reply.class);
        } catch (RestClientException e) {
            // The exception text can hold the request URL, and with it the code, so it must not reach the logs.
            throw new DeliveryException("MSG91 request failed: " + e.getClass().getSimpleName());
        }
        // MSG91 reports most errors with HTTP 200, so the body decides.
        if (reply == null || !"success".equals(reply.type())) {
            throw new DeliveryException("MSG91 refused the message: " + (reply == null ? "empty reply" : reply.message()));
        }
    }
}
