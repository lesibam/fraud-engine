package com.druzod.fraud.engine.domain.rule;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/** One rule's persisted configuration row (rule_definition). Params are JSONB-backed in persistence. */
public record RuleDefinition(
        RuleId ruleId, int version, boolean enabled, RuleMode mode,
        Map<String, Object> params, Instant updatedAt, String updatedBy
) {
    public RuleDefinition {
        Objects.requireNonNull(ruleId, "ruleId");
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(params, "params");
        params = Map.copyOf(params);
    }
}
