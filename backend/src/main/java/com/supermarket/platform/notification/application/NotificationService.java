package com.supermarket.platform.notification.application;

import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** Keeps messages for people, and knows on which phones to show them. {@link PushJob} sends them. */
@Service
public class NotificationService {

    public enum Category { ORDER, DELIVERY, PAYMENT, OFFER, STOCK, SYSTEM }

    public enum App { CUSTOMER_ANDROID, DELIVERY_ANDROID }

    private static final int MAX_BODY = 500;

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    NotificationService(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * Joins the caller's transaction, so nobody hears about something that did not happen.
     *
     * @param data for the app, such as which order to open. Phones show title and body when locked: no codes or addresses
     */
    @Transactional
    public void notify(UUID userId, Category category, String title, String body, Map<String, String> data) {
        jdbc.sql("""
                insert into notifications (user_id, category, title, body, data)
                values (:user, :category, :title, :body, cast(:data as jsonb))""")
                .param("user", userId).param("category", category.name()).param("title", title)
                .param("body", body.length() <= MAX_BODY ? body : body.substring(0, MAX_BODY))
                .param("data", json.writeValueAsString(data)).update();
    }

    /** A phone belongs to whoever signed in there last, for as long as that session lives. */
    @Transactional
    public void registerDevice(UUID userId, UUID sessionId, App app, String installationId) {
        jdbc.sql("""
                insert into device_tokens (user_id, session_id, app, installation_id) values (:user, :session, :app, :installation)
                on conflict (installation_id) do update
                set user_id = excluded.user_id, session_id = excluded.session_id, app = excluded.app, last_seen_at = now()""")
                .param("user", userId).param("session", sessionId).param("app", app.name()).param("installation", installationId).update();
    }
}
