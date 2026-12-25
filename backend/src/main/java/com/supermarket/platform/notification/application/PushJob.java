package com.supermarket.platform.notification.application;

import com.supermarket.platform.notification.application.NotificationService.App;
import com.supermarket.platform.notification.application.PushSender.Result;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Sends new messages to the phones where their owner is signed in. Several copies of the API share the work. A message is
 * claimed before it is sent, so a crash can lose one but never repeats it. The apps show the real state either way.
 */
@Component
public class PushJob {

    private record Message(UUID id, UUID userId, String title, String body, Map<String, String> data) {
    }

    private record Device(UUID id, App app, String installationId) {
    }

    private static final Logger log = LoggerFactory.getLogger(PushJob.class);
    private static final int BATCH = 100;

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final PushSender sender;

    PushJob(JdbcClient jdbc, ObjectMapper json, ObjectProvider<PushSender> sender) {
        this.jdbc = jdbc;
        this.json = json;
        this.sender = sender.getIfAvailable();
    }

    @Scheduled(fixedDelayString = "${app.push.check-every}", initialDelayString = "${app.push.check-every}")
    public void sendPending() {
        List<Message> claimed;
        do {
            claimed = claim();
            for (Message message : claimed) {
                Result result = deliver(message);
                if (result != Result.SENT) {
                    jdbc.sql("update notifications set status = :status, sent_at = null where id = :id")
                            .param("status", result == Result.GONE ? "SKIPPED" : "FAILED").param("id", message.id()).update();
                }
            }
        } while (claimed.size() == BATCH);
    }

    /** News that is a quarter of an hour old is no longer news. */
    private List<Message> claim() {
        return jdbc.sql("""
                update notifications set status = case when :possible and created_at > now() - interval '15 minutes' then 'SENT' else 'SKIPPED' end,
                       sent_at = case when :possible and created_at > now() - interval '15 minutes' then now() end
                where id in (select id from notifications where status = 'PENDING' order by created_at limit :batch for update skip locked)
                returning id, user_id, title, body, data::text as data, status""")
                .param("possible", sender != null).param("batch", BATCH)
                .query((rs, n) -> "SENT".equals(rs.getString("status"))
                        ? new Message(rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class), rs.getString("title"),
                                rs.getString("body"), json.readValue(rs.getString("data"), new TypeReference<Map<String, String>>() { }))
                        : new Message(rs.getObject("id", UUID.class), null, null, null, null)).list();
    }

    /** SENT when at least one phone took it, GONE when there is none. */
    private Result deliver(Message message) {
        if (message.userId() == null) {
            return Result.GONE;
        }
        Result best = Result.GONE;
        for (Device device : devices(message.userId())) {
            Result result;
            try {
                result = sender.send(device.installationId(), device.app() == App.DELIVERY_ANDROID ? "deliveries" : "orders",
                        message.title(), message.body(), message.data());
            } catch (RuntimeException e) {
                log.warn("Message {} could not be pushed: {}", message.id(), e.toString());
                result = Result.FAILED;
            }
            if (result == Result.GONE) {
                jdbc.sql("delete from device_tokens where id = :id").param("id", device.id()).update();
            } else if (best != Result.SENT) {
                best = result;
            }
        }
        return best;
    }

    /** Someone who has signed out must not go on seeing their messages on that phone. */
    private List<Device> devices(UUID userId) {
        return jdbc.sql("""
                select d.id, d.app, d.installation_id from device_tokens d join auth_sessions s on s.id = d.session_id
                where d.user_id = :user and s.revoked_at is null and s.expires_at > now()""").param("user", userId)
                .query((rs, n) -> new Device(rs.getObject("id", UUID.class), App.valueOf(rs.getString("app")), rs.getString("installation_id")))
                .list();
    }
}
