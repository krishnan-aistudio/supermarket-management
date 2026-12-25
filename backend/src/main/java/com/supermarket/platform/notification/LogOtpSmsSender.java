package com.supermarket.platform.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** For development: prints the code instead of sending it. Does not exist in production, so the API refuses to start there. */
@Component
@Profile("!prod")
@ConditionalOnProperty(name = "app.sms.provider", havingValue = "log")
class LogOtpSmsSender implements OtpSmsSender {

    private static final Logger log = LoggerFactory.getLogger(LogOtpSmsSender.class);

    @Override
    public void send(String phoneE164, String code) {
        log.warn("DEVELOPMENT ONLY - code for {} is {}", phoneE164, code);
    }
}
