package com.supermarket.platform.dispatch.api;

import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.dispatch.application.DispatchViews.TrackingView;
import com.supermarket.platform.dispatch.application.TrackingService;
import com.supermarket.platform.dispatch.application.TrackingSignals;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PingMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Pushes live tracking. The first message has to carry an access token and an order. Every change is looked up again for the
 * person who watches, so what they may see is decided in one place, {@link TrackingService}.
 */
@Component
class TrackingSocket extends TextWebSocketHandler implements MessageListener {

    static final String MANAGE = "delivery:manage";

    /** Tells the app to come back with a fresh token. */
    static final CloseStatus SIGN_IN_AGAIN = new CloseStatus(4401, "Sign in again");
    static final CloseStatus NOT_YOURS = new CloseStatus(4404, "Order not found");

    /** A watcher without an order has not signed in yet. */
    private record Watcher(WebSocketSession session, Instant until, UUID orderId, UUID userId, boolean staff) {
    }

    private static final Logger log = LoggerFactory.getLogger(TrackingSocket.class);
    private static final Duration TIME_TO_SIGN_IN = Duration.ofSeconds(10);
    private static final int SEND_TIME_LIMIT_MS = 5_000;
    private static final int SEND_BUFFER_BYTES = 64 * 1024;

    private final Map<String, Watcher> watchers = new ConcurrentHashMap<>();
    private final TrackingService tracking;
    private final JwtDecoder tokens;
    private final ObjectMapper json;
    private final Clock clock;

    TrackingSocket(TrackingService tracking, JwtDecoder tokens, ObjectMapper json, Clock clock) {
        this.tracking = tracking;
        this.tokens = tokens;
        this.json = json;
        this.clock = clock;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        watchers.put(session.getId(), new Watcher(new ConcurrentWebSocketSessionDecorator(session, SEND_TIME_LIMIT_MS, SEND_BUFFER_BYTES),
                clock.instant().plus(TIME_TO_SIGN_IN), null, null, false));
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        Watcher waiting = watchers.get(session.getId());
        if (waiting == null || waiting.orderId() != null) {
            return; // Nothing else is expected from an app that is already watching.
        }
        Watcher watcher;
        try {
            JsonNode hello = json.readTree(message.getPayload());
            UUID order = UUID.fromString(hello.path("orderId").asString());
            Jwt token = tokens.decode(hello.path("token").asString());
            List<String> permissions = token.getClaimAsStringList("permissions");
            boolean staff = permissions != null && permissions.contains(MANAGE);
            if (!staff && (permissions == null || !permissions.contains("shop:use"))) {
                close(waiting, SIGN_IN_AGAIN);
                return;
            }
            watcher = new Watcher(waiting.session(), token.getExpiresAt(), order, UUID.fromString(token.getSubject()), staff);
        } catch (JwtException e) {
            close(waiting, SIGN_IN_AGAIN);
            return;
        } catch (JacksonException | IllegalArgumentException e) {
            close(waiting, CloseStatus.BAD_DATA);
            return;
        }
        watchers.put(session.getId(), watcher);
        show(watcher);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        watchers.remove(session.getId());
    }

    /** An order changed, on this or another instance. */
    @Override
    public void onMessage(Message message, byte[] pattern) {
        UUID order = UUID.fromString(new String(message.getBody(), StandardCharsets.UTF_8));
        watchers.values().stream().filter(watcher -> order.equals(watcher.orderId())).forEach(this::show);
    }

    /** Keeps connections open through proxies, and ends those that never signed in or whose token ran out. */
    @Scheduled(fixedDelay = 20_000, initialDelay = 20_000)
    void tend() {
        Instant now = clock.instant();
        for (Watcher watcher : watchers.values()) {
            if (now.isAfter(watcher.until())) {
                close(watcher, SIGN_IN_AGAIN);
            } else {
                send(watcher, new PingMessage());
            }
        }
    }

    /** One at a time for each watcher, so that an older state never arrives after a newer one. */
    private void show(Watcher watcher) {
        synchronized (watcher.session()) {
            TrackingView view;
            try {
                view = tracking.follow(watcher.userId(), watcher.staff(), watcher.orderId());
            } catch (ApiException e) {
                close(watcher, NOT_YOURS);
                return;
            } catch (RuntimeException e) {
                // The app asks by itself every now and then, so it catches up.
                log.warn("Could not read the tracking of order {}: {}", watcher.orderId(), e.toString());
                return;
            }
            send(watcher, new TextMessage(json.writeValueAsString(view)));
        }
    }

    private void send(Watcher watcher, WebSocketMessage<?> message) {
        try {
            watcher.session().sendMessage(message);
        } catch (IOException | RuntimeException e) {
            close(watcher, CloseStatus.SESSION_NOT_RELIABLE);
        }
    }

    private void close(Watcher watcher, CloseStatus status) {
        watchers.remove(watcher.session().getId());
        try {
            watcher.session().close(status);
        } catch (IOException | RuntimeException e) {
            log.debug("A connection was gone before it could be closed: {}", e.toString());
        }
    }
}
