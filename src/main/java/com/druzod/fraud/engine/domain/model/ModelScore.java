package com.druzod.fraud.engine.domain.model;

import java.util.Map;
import java.util.Objects;

/**
 * Result of ML scoring (Stage 3/4). {@code fraudProbability} is a calibrated probability —
 * a different scale from the deterministic rule score; the two are combined only through
 * the calibrated decision-aggregation policy, never by naive addition.
 *
 * @param contributions feature name -> contribution (e.g. SHAP values) when the model provides them; may be empty
 */
public record ModelScore(
        double fraudProbability,
        String modelVersion,
        String featureSchemaVersion,
        Map<String, Double> contributions
) {
    public ModelScore {
        Objects.requireNonNull(modelVersion, "modelVersion");
        Objects.requireNonNull(featureSchemaVersion, "featureSchemaVersion");
        if (fraudProbability < 0.0 || fraudProbability > 1.0) {
            throw new IllegalArgumentException("fraudProbability must be 0..1");
        }
        contributions = contributions == null ? Map.of() : Map.copyOf(contributions);
    }
}
