package com.druzod.fraud.engine.domain.port;

import com.druzod.fraud.engine.domain.model.PersistedAnalystSummary;

import java.util.List;
import java.util.UUID;

/** Persistence for generated analyst summaries (separate from fraud decisions). */
public interface AnalystSummaryPort {
    PersistedAnalystSummary save(PersistedAnalystSummary summary);

    List<PersistedAnalystSummary> findByEvaluationId(UUID evaluationId);
}
