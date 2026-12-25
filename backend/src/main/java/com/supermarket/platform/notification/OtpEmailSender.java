package com.supermarket.platform.notification;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/** Sends a one-time code by email over SMTP. */
@Component
public class OtpEmailSender {

    private final JavaMailSender mail;
    private final String from;

    OtpEmailSender(JavaMailSender mail, @Value("${app.mail.from}") String from) {
        this.mail = mail;
        this.from = from;
    }

    public void send(String address, String code) {
        var message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(address);
        message.setSubject("Your verification code");
        message.setText("Your verification code is " + code + ".\n\nIf you did not ask for it, ignore this email.");
        try {
            mail.send(message);
        } catch (MailException e) {
            throw new DeliveryException("SMTP delivery failed", e);
        }
    }
}
