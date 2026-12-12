package com.druzod.fraud.engine.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "fraud.engine")
public record FraudEngineProperties(
        Decision decision,
        String onRuleError,
        History history,
        Registry registry
) {
    public FraudEngineProperties {
        if (decision == null) decision = new Decision(30, 70);
        if (onRuleError == null) onRuleError = "fail-open";
        if (history == null) history = new History(Duration.ofDays(30), 1000);
        if (registry == null) registry = new Registry(Duration.ofSeconds(30));
    }

    public record Decision(int reviewThreshold, int blockThreshold) {
    }

    public record History(Duration maxLookback, int maxTransactions) {
    }

    public record Registry(Duration pollInterval) {
    }
}
