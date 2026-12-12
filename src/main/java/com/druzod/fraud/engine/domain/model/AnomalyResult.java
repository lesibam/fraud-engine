package com.druzod.fraud.engine.domain.model;

import java.util.Map;
import java.util.Objects;

/**
 * Result of the (Stage 7) adaptive anomaly scorer — a separate signal, intentionally not
 * merged with GBM probabilities without calibration.
 *
 * @param score anomaly score ≥ 0 (higher = more anomalous); scale is scorer-defined
 */
public record AnomalyResult(double score, String modelVersion, Map<String, Double> contributions) {
    public AnomalyResult {
        Objects.requireNonNull(modelVersion, "modelVersion");
        contributions = contributions == null ? Map.of() : Map.copyOf(contributions);
    }
}
