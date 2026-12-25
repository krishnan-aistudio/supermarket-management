package com.supermarket.platform.inventory.application;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Takes expired goods off sale just after midnight, and records each as a loss. */
@Component
public class ExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(ExpiryJob.class);

    private final StockService stock;

    ExpiryJob(StockService stock) {
        this.stock = stock;
    }

    @Scheduled(cron = "${app.inventory.expiry-cron}", zone = "${app.time-zone}")
    public void writeOffExpiredStock() {
        int written = 0;
        for (Object[] row : stock.expiredBatches()) {
            try {
                written += stock.writeOffExpired((UUID) row[0], (UUID) row[1]) ? 1 : 0;
            } catch (RuntimeException e) {
                // One bad batch must not keep the others on sale.
                log.error("Could not write off expired batch {}", row[0], e);
            }
        }
        if (written > 0) {
            log.info("Wrote off {} expired batches", written);
        }
    }
}
