package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.model.Evaluation;
import com.druzod.fraud.engine.domain.model.Transaction;

/**
 * Orchestrates one evaluation (§7 steps 1–7). Pure orchestration: no persistence.
 * Implementations must isolate rule failures (D3) and use event time only (D5).
 */
public interface RuleEngine {
    Evaluation evaluate(Transaction transaction);

    /**
     * Full evaluation including optional ML scoring. The returned snapshot is the exact
     * configuration the evaluation used; modelScore/features are present only when ML
     * actually scored (SHADOW or ACTIVE). Default delegates to rules-only evaluate().
     */
    default EngineResult evaluateWithAi(Transaction transaction) {
        return new EngineResult(evaluate(transaction),
                java.util.Optional.empty(), java.util.Optional.empty(),
                com.druzod.fraud.engine.domain.model.AiConfigSnapshot.off());
    }

    record EngineResult(
            Evaluation evaluation,
            java.util.Optional<com.druzod.fraud.engine.domain.model.ModelScore> modelScore,
            java.util.Optional<com.druzod.fraud.engine.domain.model.FraudFeatureVector> features,
            com.druzod.fraud.engine.domain.model.AiConfigSnapshot aiSnapshot
    ) {
    }
}
