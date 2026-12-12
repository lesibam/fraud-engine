package com.druzod.fraud.engine.domain.port;

import com.druzod.fraud.engine.domain.model.AnomalyResult;
import com.druzod.fraud.engine.domain.model.FraudFeatureVector;

import java.util.Optional;

/** Adaptive anomaly scoring port (Stage 7). Optional adapter; empty = unavailable/disabled. */
public interface AnomalyScorerPort {
    Optional<AnomalyResult> score(FraudFeatureVector features);
}
