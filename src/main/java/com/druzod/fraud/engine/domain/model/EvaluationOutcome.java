package com.druzod.fraud.engine.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One recorded disposition for an evaluation. Append-only: corrections are new rows with a
 * higher {@code version}; the current disposition is the latest row (audit history preserved).
 *
 * @param source free-form origin tag, e.g. MANUAL, CHARGEBACK, ANALYST_REVIEW (max 30 chars)
 */
public record EvaluationOutcome(
        UUID id,
        UUID evaluationId,
        TransactionId transactionId,
        FraudOutcome outcome,
        String dispositionReason,
        String recordedBy,
        Instant recordedAt,
        String source,
        int version
) {
    public EvaluationOutcome {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(evaluationId, "evaluationId");
        Objects.requireNonNull(transactionId, "transactionId");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(recordedBy, "recordedBy");
        Objects.requireNonNull(recordedAt, "recordedAt");
        Objects.requireNonNull(source, "source");
        if (recordedBy.length() > 150) throw new IllegalArgumentException("recordedBy max 150 chars");
        if (source.length() > 30 || source.isBlank()) throw new IllegalArgumentException("source must be non-blank, max 30 chars");
        if (version < 1) throw new IllegalArgumentException("version must be >= 1");
    }
}
