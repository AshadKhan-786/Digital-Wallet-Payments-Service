package com.ashadkhan.wallet.config;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
public class AppConfig {

    /** The single source of time, so tests can control it. All timestamps are UTC. */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
