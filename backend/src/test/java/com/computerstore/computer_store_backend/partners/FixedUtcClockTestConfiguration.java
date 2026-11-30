package com.computerstore.computer_store_backend.partners;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

/** Fixed UTC clock for isolated database integration tests that assert persisted audit timestamps. */
@TestConfiguration(proxyBeanMethods = false)
public class FixedUtcClockTestConfiguration {

    public static final Instant NOW = Instant.parse("2030-01-02T03:04:05.123456Z");

    @Bean
    @Primary
    Clock fixedTestUtcClock() {
        return Clock.fixed(NOW, ZoneOffset.UTC);
    }
}
