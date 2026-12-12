package com.druzod.fraud.engine.application.usecase;

import com.druzod.fraud.engine.domain.model.PersistedAnalystSummary;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GenerateAnalystSummaryUseCase {
    /** Generates (and persists) a summary, or empty when the analyst assistant is disabled/unavailable. */
    Optional<PersistedAnalystSummary> generate(UUID evaluationId, String actor);

    List<PersistedAnalystSummary> history(UUID evaluationId);
}
