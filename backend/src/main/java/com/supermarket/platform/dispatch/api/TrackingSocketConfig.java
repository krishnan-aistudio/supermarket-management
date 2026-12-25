package com.supermarket.platform.dispatch.api;

import com.supermarket.platform.dispatch.application.TrackingSignals;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskExecutor;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.socket.server.support.DefaultHandshakeHandler;
import org.springframework.web.socket.server.support.WebSocketHandlerMapping;
import org.springframework.web.socket.server.support.WebSocketHttpRequestHandler;

/**
 * Mapped by hand instead of with {@code @EnableWebSocket}, which would replace the scheduler that our jobs run on. Any website
 * may connect: there are no cookies, so a page without the customer's token learns nothing.
 */
@Configuration
class TrackingSocketConfig {

    @Bean
    WebSocketHandlerMapping trackingSocketMapping(TrackingSocket socket) {
        var mapping = new WebSocketHandlerMapping();
        mapping.setUrlMap(Map.of("/api/v1/live/tracking", new WebSocketHttpRequestHandler(socket, new DefaultHandshakeHandler())));
        mapping.setOrder(1); // Before the handler for files, which takes every path.
        return mapping;
    }

    @Bean
    RedisMessageListenerContainer trackingListener(RedisConnectionFactory redis, TrackingSocket socket,
                                                   @Qualifier("applicationTaskExecutor") TaskExecutor executor) {
        var container = new RedisMessageListenerContainer();
        container.setConnectionFactory(redis);
        container.setTaskExecutor(executor);
        container.addMessageListener(socket, new ChannelTopic(TrackingSignals.CHANNEL));
        return container;
    }
}
