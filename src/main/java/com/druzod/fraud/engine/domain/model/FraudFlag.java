package com.druzod.fraud.engine.domain.model;

import com.druzod.fraud.engine.domain.rule.RuleId;

import java.util.Map;
import java.util.Objects;

/** A persisted fired-rule outcome (ACTIVE or SHADOW). */
public record FraudFlag(
        RuleId ruleId, int ruleVersion, Severity severity, int score,
        String reason, Map<String, Object> evidence, boolean shadow
) {
    public FraudFlag {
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
