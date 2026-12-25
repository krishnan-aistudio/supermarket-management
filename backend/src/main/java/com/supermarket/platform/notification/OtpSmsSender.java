package com.supermarket.platform.notification;

/** Sends a one-time code by SMS. */
public interface OtpSmsSender {

    /** @throws DeliveryException if the provider did not accept the message */
    void send(String phoneE164, String code);
}
