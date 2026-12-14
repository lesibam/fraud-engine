package com.druzod.fraud.engine.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "fraud.engine")
public record FraudEngineProperties(
        Decision decision,
        String onRuleError,
        History history,
        Registry registry,
        Retention retention,
        Suppression suppression
) {
    public FraudEngineProperties {
        if (decision == null) decision = new Decision(30, 70);
        if (onRuleError == null) onRuleError = "fail-open";
        if (history == null) history = new History(Duration.ofDays(30), 1000);
        if (registry == null) registry = new Registry(Duration.ofSeconds(30));
        if (retention == null) retention = new Retention(365);
        if (suppression == null) suppression = new Suppression(Duration.ofMinutes(60));
    }

    /** Back-compat constructor (pre-AUD-06 call sites/tests): suppression defaults apply. */
    public FraudEngineProperties(Decision decision, String onRuleError, History history,
                                 Registry registry, Retention retention) {
        this(decision, onRuleError, history, registry, retention, null);
    }

    /** AUD-06 alert suppression: repeat flags for the same (customer, rule) within the
     *  cooldown are not persisted again (evaluation + outbox still written). Zero disables. */
    public record Suppression(Duration cooldown) {
        public Suppression {
            if (cooldown == null) cooldown = Duration.ofMinutes(60);
        }
    }

    /** Data retention: transactions (with their evaluations/flags via cascade) older than this are pruned nightly. 0 disables. */
    public record Retention(int transactionDays) {
    }

    /**
     * @param mandatoryBlockRuleIds rule ids whose ACTIVE firing forces BLOCK regardless
     *                              of aggregate score (AUD-02 mandatory-control path);
     *                              null/omitted defaults to {@code ["blocklist"]}.
     */
    public record Decision(int reviewThreshold, int blockThreshold, java.util.List<String> mandatoryBlockRuleIds) {
        public Decision {
            if (mandatoryBlockRuleIds == null) {
                mandatoryBlockRuleIds = java.util.List.of("blocklist");
            } else {
                mandatoryBlockRuleIds = mandatoryBlockRuleIds.stream()
                        .filter(java.util.Objects::nonNull)
                        .map(s -> s.trim().toLowerCase(java.util.Locale.ROOT))
                        .filter(s -> !s.isEmpty())
                        .toList();
            }
        }

        public Decision(int reviewThreshold, int blockThreshold) {
            this(reviewThreshold, blockThreshold, null);
        }
    }

    public record History(Duration maxLookback, int maxTransactions) {
    }

    public record Registry(Duration pollInterval) {
    }
}
