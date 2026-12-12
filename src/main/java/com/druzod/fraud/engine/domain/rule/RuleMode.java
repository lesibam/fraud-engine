package com.druzod.fraud.engine.domain.rule;

public enum RuleMode {
    /** Contributes to the decision. */
    ACTIVE,
    /** Evaluated and persisted, excluded from scoring. Use to measure a new rule against live traffic. */
    SHADOW
}
