package com.druzod.fraud.engine.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** A stored analyst summary with provider/model provenance (kept separate from the fraud decision). */
public record PersistedAnalystSummary(
        UUID id,
        UUID evaluationId,
        String provider,
        String model,
        FraudCaseSummary summary,
        Instant generatedAt
) {
    public PersistedAnalystSummary {
        Objects.requireNonNull(evaluationId, "evaluationId");
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(summary, "summary");
        Objects.requireNonNull(generatedAt, "generatedAt");
    }
}
