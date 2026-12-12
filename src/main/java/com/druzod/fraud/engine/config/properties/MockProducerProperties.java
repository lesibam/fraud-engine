package com.druzod.fraud.engine.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Dev-only event generator, active only under the `mock-producer` profile (see application-mock-producer.yaml). */
@ConfigurationProperties(prefix = "fraud.mock-producer")
public record MockProducerProperties(boolean enabled, int ratePerSecond, int customers) {
    public MockProducerProperties {
        if (ratePerSecond < 1) ratePerSecond = 5;
        if (customers < 1) customers = 20;
    }
}
