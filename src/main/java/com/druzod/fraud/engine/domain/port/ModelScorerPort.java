package com.druzod.fraud.engine.domain.port;

import com.druzod.fraud.engine.domain.model.FraudFeatureVector;
import com.druzod.fraud.engine.domain.model.ModelScore;

import java.util.Optional;

/**
 * Supervised ML scoring port (Stage 4). Implementations are optional adapters:
 * disabled/unavailable/incompatible models return {@link Optional#empty()} and must
 * never throw into the evaluation path (fail-open is handled by the engine).
 * Implementations must reject feature vectors whose schemaVersion they don't support.
 */
public interface ModelScorerPort {
    Optional<ModelScore> score(FraudFeatureVector features, String modelVersion);
}
