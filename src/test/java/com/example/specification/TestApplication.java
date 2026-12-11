package com.example.specification;

import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

@SpringBootApplication
public class TestApplication {

    /**
     * A single fixed-zone clock, as an application would define from a
     * configuration property; frozen here so the statistics tests are
     * deterministic (12:00 on 2026-03-18 in Istanbul).
     */
    @Bean
    Clock clock() {
        return Clock.fixed(Instant.parse("2026-03-18T09:00:00Z"), ZoneId.of("Europe/Istanbul"));
    }
}
