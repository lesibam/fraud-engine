package com.druzod.fraud.engine.domain.rule;

import java.util.Objects;

/** Lower-kebab-case rule identifier, e.g. {@code "amount-threshold"}. */
public record RuleId(String value) {
    public RuleId {
        Objects.requireNonNull(value, "value");
        if (!value.matches("[a-z0-9]+(-[a-z0-9]+)*")) {
            throw new IllegalArgumentException("RuleId must be lower-kebab-case: " + value);
        }
    }
}
