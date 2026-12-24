package com.supermarket.platform.notification;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class Msg91OtpSmsSenderTest {

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final Msg91OtpSmsSender sender = new Msg91OtpSmsSender(builder,
            new Msg91OtpSmsSender.Settings("https://control.msg91.com", "key-1", "tpl-1"));

    @Test
    void sendsTheCodeWithTheTemplateAndKey() {
        server.expect(requestTo("https://control.msg91.com/api/v5/otp?template_id=tpl-1&mobile=919876543210&otp=012345"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("authkey", "key-1"))
                .andRespond(withSuccess("{\"type\":\"success\",\"request_id\":\"r1\"}", MediaType.APPLICATION_JSON));
        sender.send("+919876543210", "012345");
        server.verify();
    }

    @Test
    void treatsAnErrorBodyAsFailureEvenWithHttp200() {
        server.expect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"type\":\"error\",\"message\":\"Auth Key missing\"}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> sender.send("+919876543210", "012345"))
                .isInstanceOf(DeliveryException.class).hasMessageContaining("Auth Key missing");
    }

    @Test
    void neverPutsTheCodeInAnError() {
        server.expect(method(HttpMethod.POST)).andRespond(withException(new IOException("timed out")));
        assertThatThrownBy(() -> sender.send("+919876543210", "012345"))
                .isInstanceOf(DeliveryException.class).hasNoCause()
                .message().doesNotContain("012345");
    }

    @Test
    void refusesToStartWithoutCredentials() {
        assertThatThrownBy(() -> new Msg91OtpSmsSender(builder, new Msg91OtpSmsSender.Settings("https://x", "", "t")))
                .hasMessageContaining("MSG91_AUTH_KEY");
    }
}
