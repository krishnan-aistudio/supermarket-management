package com.supermarket.platform.common.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class CommonConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
