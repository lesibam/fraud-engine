package com.druzod.fraud.engine.domain.model;

import java.util.Objects;
import java.util.UUID;

/** Reference to an evaluation carrying a trainable latest outcome (CONFIRMED_FRAUD or LEGITIMATE). */
public record LabeledEvaluationRef(UUID evaluationId, TransactionId transactionId, FraudOutcome outcome) {
    public LabeledEvaluationRef {
        Objects.requireNonNull(evaluationId, "evaluationId");
        Objects.requireNonNull(transactionId, "transactionId");
        Objects.requireNonNull(outcome, "outcome");
    }
}
