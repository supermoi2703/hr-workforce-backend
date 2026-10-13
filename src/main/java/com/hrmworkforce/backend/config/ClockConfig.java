package com.hrmworkforce.backend.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class ClockConfig {

    /**
     * Inject Clock thay vì gọi Instant.now() trực tiếp để test cố định được thời gian.
     */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
