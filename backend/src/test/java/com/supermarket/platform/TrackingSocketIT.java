package com.supermarket.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.JsonNode;

/** Connects through a real port, because a WebSocket needs a real server. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TrackingSocketIT extends DeliveryFixture {

    @LocalServerPort
    private int port;

    private final class Listener extends TextWebSocketHandler {

        private final BlockingQueue<JsonNode> views = new LinkedBlockingQueue<>();
        private final CompletableFuture<CloseStatus> closed = new CompletableFuture<>();

        @Override
        protected void handleTextMessage(WebSocketSession session, TextMessage message) {
            views.add(json.readTree(message.getPayload()));
        }

        @Override
        public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
            closed.complete(status);
        }

        private JsonNode next() throws InterruptedException {
            JsonNode view = views.poll(10, TimeUnit.SECONDS);
            assertThat(view).as("a message within ten seconds").isNotNull();
            return view;
        }

        private JsonNode until(String status) throws InterruptedException {
            JsonNode view = next();
            while (!view.get("status").asString().equals(status)) {
                view = next();
            }
            return view;
        }
    }

    private Listener connect(Object hello) throws Exception {
        var listener = new Listener();
        WebSocketSession session = new StandardWebSocketClient()
                .execute(listener, null, URI.create("ws://localhost:" + port + "/api/v1/live/tracking")).get(10, TimeUnit.SECONDS);
        session.sendMessage(new TextMessage(json.writeValueAsString(hello)));
        return listener;
    }

    @Test
    void customersSeeEachChangeAtOnce() throws Exception {
        Place kochi = place();
        Rider rahul = riderOnDuty(kochi.zone());
        String order = waitingOrder(kochi.shopper(), "UPI");
        Listener asha = connect(Map.of("token", kochi.shopper().token(), "orderId", order));
        assertThat(asha.until("READY_FOR_DISPATCH").hasNonNull("courier")).isFalse();
        onTheRoad(order, rahul);
        assertThat(asha.until("OUT_FOR_DELIVERY").get("deliveryCode").asString()).matches("\\d{4}");
        position(rahul, 9.9320);
        JsonNode view = asha.next();
        while (view.at("/position/latitude").asDouble() != 9.932) {
            view = asha.next();
        }
        deliveryStatus(order, "DELIVERED");
        assertThat(asha.until("DELIVERED").hasNonNull("position")).isFalse();
    }

    @Test
    void strangersAreSentAway() throws Exception {
        Place kochi = place();
        String order = waitingOrder(kochi.shopper(), "UPI");
        assertThat(connect(Map.of("token", customerToken(), "orderId", order)).closed.get(10, TimeUnit.SECONDS).getCode()).isEqualTo(4404);
        assertThat(connect(Map.of("token", "nonsense", "orderId", order)).closed.get(10, TimeUnit.SECONDS).getCode()).isEqualTo(4401);
        assertThat(connect(Map.of("token", kochi.shopper().token())).closed.get(10, TimeUnit.SECONDS).getCode()).isEqualTo(1007);
        assertThat(connect(Map.of("token", riderOnDuty(kochi.zone()).token(), "orderId", order)).closed.get(10, TimeUnit.SECONDS).getCode()).isEqualTo(4401);
    }
}
