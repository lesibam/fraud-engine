package com.druzod.fraud.engine.adapter.in.rest.dto;

import com.druzod.fraud.engine.domain.model.EvaluationOutcome;
import com.druzod.fraud.engine.domain.model.FraudOutcome;

import java.time.Instant;
import java.util.UUID;

public record OutcomeResponse(
        UUID id,
        UUID evaluationId,
        UUID transactionId,
        FraudOutcome outcome,
        String dispositionReason,
        String recordedBy,
        Instant recordedAt,
        String source,
        int version,
        String status
) {
    public static OutcomeResponse from(EvaluationOutcome o) {
        return new OutcomeResponse(o.id(), o.evaluationId(), o.transactionId().value(), o.outcome(),
                o.dispositionReason(), o.recordedBy(), o.recordedAt(), o.source(), o.version(), "RECORDED");
    }
}
