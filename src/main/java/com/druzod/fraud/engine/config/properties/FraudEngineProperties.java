package com.druzod.fraud.engine.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "fraud.engine")
public record FraudEngineProperties(
        Decision decision,
        String onRuleError,
        History history,
        Registry registry,
        Retention retention
) {
    public FraudEngineProperties {
        if (decision == null) decision = new Decision(30, 70);
        if (onRuleError == null) onRuleError = "fail-open";
        if (history == null) history = new History(Duration.ofDays(30), 1000);
        if (registry == null) registry = new Registry(Duration.ofSeconds(30));
        if (retention == null) retention = new Retention(365);
    }

    /** Data retention: transactions (with their evaluations/flags via cascade) older than this are pruned nightly. 0 disables. */
    public record Retention(int transactionDays) {
    }

    public record Decision(int reviewThreshold, int blockThreshold) {
    }

    public record History(Duration maxLookback, int maxTransactions) {
    }

    public record Registry(Duration pollInterval) {
    }
}
