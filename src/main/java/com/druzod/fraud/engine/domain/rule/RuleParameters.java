package com.druzod.fraud.engine.domain.rule;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Set;

/**
 * Typed access to a rule's configuration. Backed by JSONB in {@code rule_definition.params}.
 * Getters throw {@link RuleEvaluationException} on a missing or mistyped key — a misconfigured
 * rule must surface as {@code Errored}, not silently default.
 * Implementations must be pure and immutable.
 */
public interface RuleParameters {
    BigDecimal decimal(String key);

    int integer(String key);

    /** ISO-8601 duration, e.g. {@code "PT10M"}. */
    Duration duration(String key);

    String string(String key);

    Set<String> stringSet(String key);

    boolean bool(String key);

    /** @return the fallback if the key is absent; still throws if present but mistyped (except null handling). */
    <T> T orElse(String key, T fallback);

    /** Nested map access helper used by amount-threshold style params. */
    default BigDecimal decimalOrDefault(String key, BigDecimal fallback) {
        return orElse(key, fallback);
    }
}
