package com.druzod.fraud.engine.domain.model;

/** Confirmed disposition of an evaluation (Stage 1 outcome capture). INCONCLUSIVE rows are excluded from supervised training by default. */
public enum FraudOutcome {
    CONFIRMED_FRAUD,
    LEGITIMATE,
    INCONCLUSIVE
}
