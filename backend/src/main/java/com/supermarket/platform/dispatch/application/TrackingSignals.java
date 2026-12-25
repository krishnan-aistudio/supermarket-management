package com.supermarket.platform.dispatch.application;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Tells every instance of the API that something about an order's delivery changed. Only the order's id travels: whoever has
 * someone watching looks up what that person may see.
 */
@Component
public class TrackingSignals {

    public static final String CHANNEL = "delivery-tracking";
    private static final Logger log = LoggerFactory.getLogger(TrackingSignals.class);

    private final StringRedisTemplate redis;

    TrackingSignals(StringRedisTemplate redis) {
        this.redis = redis;
    }

    void changed(UUID orderId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send(orderId);
                }
            });
        } else {
            send(orderId);
        }
    }

    /** Apps also ask by themselves now and then, so a lost signal only means a delay. */
    private void send(UUID orderId) {
        try {
            redis.convertAndSend(CHANNEL, orderId.toString());
        } catch (RuntimeException e) {
            log.warn("Could not announce a change to order {}: {}", orderId, e.toString());
        }
    }
}
