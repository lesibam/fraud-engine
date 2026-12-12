package com.druzod.fraud.engine.application.dto;

import com.druzod.fraud.engine.domain.model.FraudOutcome;

import java.util.Objects;
import java.util.UUID;

public record RecordOutcomeCommand(
        UUID evaluationId,
        FraudOutcome outcome,
        String reason,
        String source,
        String actor
) {
    public RecordOutcomeCommand {
        Objects.requireNonNull(evaluationId, "evaluationId");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(actor, "actor");
        source = (source == null || source.isBlank()) ? "MANUAL" : source;
    }
}
