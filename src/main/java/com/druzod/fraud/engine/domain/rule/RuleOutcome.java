package com.druzod.fraud.engine.domain.rule;

import com.druzod.fraud.engine.domain.model.Severity;

import java.util.Map;
import java.util.Objects;

/** A rule's verdict. Sealed so the engine's handling is exhaustive. */
public sealed interface RuleOutcome {

    RuleId ruleId();

    int ruleVersion();

    record NotFired(RuleId ruleId, int ruleVersion) implements RuleOutcome {
        public NotFired {
            Objects.requireNonNull(ruleId, "ruleId");
        }
    }

    /**
     * @param score    0–100 contribution to the transaction's risk score
     * @param reason   one human-readable sentence; goes straight into the UI and the audit log
     * @param evidence the values the rule actually compared, for forensics. Keys are snake_case.
     */
    record Fired(
            RuleId ruleId, int ruleVersion, Severity severity, int score,
            String reason, Map<String, Object> evidence
    ) implements RuleOutcome {
        public Fired {
            Objects.requireNonNull(ruleId, "ruleId");
            Objects.requireNonNull(severity, "severity");
            Objects.requireNonNull(reason, "reason");
            Objects.requireNonNull(evidence, "evidence");
            if (score < 0 || score > 100) {
                throw new IllegalArgumentException("score must be 0..100");
            }
            evidence = Map.copyOf(evidence);
        }
    }

    record Errored(RuleId ruleId, int ruleVersion, String message) implements RuleOutcome {
        public Errored {
            Objects.requireNonNull(ruleId, "ruleId");
            Objects.requireNonNull(message, "message");
        }
    }
}
