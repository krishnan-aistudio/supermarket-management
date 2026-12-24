package com.supermarket.platform.common.config;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** The date on the shop's wall. Times are stored in UTC, but "expires today" depends on where the shop is. */
@Component
public class BusinessDay {

    private final Clock clock;

    BusinessDay(Clock clock, @Value("${app.time-zone}") ZoneId zone) {
        this.clock = clock.withZone(zone);
    }

    public LocalDate today() {
        return LocalDate.now(clock);
    }
}
