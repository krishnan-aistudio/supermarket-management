package com.supermarket.platform.payment.application;

import com.supermarket.platform.payment.gateway.PaymentGateway;
import com.supermarket.platform.payment.gateway.PaymentGateway.GatewayEvent;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Remembers which of the gateway's messages were dealt with, because gateways send them more than once. */
@Service
public class WebhookLog {

    private final PaymentGateway gateway;
    private final JdbcClient jdbc;

    WebhookLog(ObjectProvider<PaymentGateway> gateway, JdbcClient jdbc) {
        this.gateway = gateway.getIfAvailable();
        this.jdbc = jdbc;
    }

    /** Empty when the message was not signed by the gateway. */
    public Optional<GatewayEvent> read(byte[] body, String signature) {
        return gateway == null ? Optional.empty() : Optional.ofNullable(gateway.readEvent(body, signature));
    }

    /** @return false when it was dealt with before */
    @Transactional
    public boolean start(String eventId, GatewayEvent event) {
        // The gateway's text holds names and phone numbers, which nobody needs here.
        jdbc.sql("""
                insert into payment_webhook_events (provider, event_id, event_type, payload)
                values (:provider, :id, :type, jsonb_strip_nulls(jsonb_build_object('orderId', cast(:order as text), 'refundId', cast(:refund as text))))
                on conflict do nothing""")
                .param("provider", gateway.name()).param("id", eventId).param("type", event.type())
                .param("order", event.orderId()).param("refund", event.refundId()).update();
        return jdbc.sql("select processed_at is null from payment_webhook_events where provider = :provider and event_id = :id")
                .param("provider", gateway.name()).param("id", eventId).query(Boolean.class).single();
    }

    @Transactional
    public void finish(String eventId) {
        jdbc.sql("update payment_webhook_events set processed_at = now() where provider = :provider and event_id = :id")
                .param("provider", gateway.name()).param("id", eventId).update();
    }
}
