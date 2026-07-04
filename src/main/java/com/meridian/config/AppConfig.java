package com.meridian.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * Core beans. Injecting {@link Clock} instead of calling Instant.now() keeps
 * every timestamp in the system testable — swap in Clock.fixed() and time
 * stands still for assertions.
 */
@Configuration
public class AppConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
