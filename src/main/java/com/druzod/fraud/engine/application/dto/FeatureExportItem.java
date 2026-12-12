package com.druzod.fraud.engine.application.dto;

import com.druzod.fraud.engine.domain.model.Decision;
import com.druzod.fraud.engine.domain.model.FraudFeatureVector;
import com.druzod.fraud.engine.domain.model.FraudOutcome;

import java.util.Objects;
import java.util.UUID;

/** One labeled training/evaluation row exported for the offline ML pipeline (Stage 2/3). */
public record FeatureExportItem(
        UUID evaluationId,
        UUID transactionId,
        Decision decision,
        int ruleScore,
        FraudOutcome outcome,
        FraudFeatureVector features
) {
    public FeatureExportItem {
        Objects.requireNonNull(evaluationId, "evaluationId");
        Objects.requireNonNull(transactionId, "transactionId");
        Objects.requireNonNull(decision, "decision");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(features, "features");
    }
}
