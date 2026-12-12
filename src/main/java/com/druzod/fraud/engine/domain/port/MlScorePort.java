package com.druzod.fraud.engine.domain.port;

import com.druzod.fraud.engine.domain.model.AiConfigSnapshot;
import com.druzod.fraud.engine.domain.model.FraudFeatureVector;
import com.druzod.fraud.engine.domain.model.ModelScore;

import java.util.UUID;

/**
 * Persists the ML result (and the feature snapshot it was computed from) alongside an
 * evaluation, in the same DB transaction. This is what makes SHADOW comparison and
 * offline training/evaluation possible. Called only when ML actually scored.
 */
public interface MlScorePort {
    void persist(UUID evaluationId, ModelScore score, FraudFeatureVector features, AiConfigSnapshot configSnapshot);
}
