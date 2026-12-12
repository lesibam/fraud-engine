package com.druzod.fraud.engine.domain.model;

import java.util.Objects;

/**
 * One consistent AI/ML configuration snapshot (exitentire evaluation reads exactly one).
 * Persisted append-only in ai_runtime_config (see AiConfigPort); the scoringConfigurationVersion
 * increments on every change so evaluations can be reconstructed and changes audited.
 *
 * @param modelVersion approved model artifact version, or "none" when no model is configured
 */
public record AiConfigSnapshot(
        boolean mlEnabled,
        MlMode mlMode,
        boolean analystEnabled,
        boolean anomalyEnabled,
        String modelVersion,
        String featureSchemaVersion,
        int scoringConfigurationVersion,
        double minimumConfidence,
        boolean reviewBandOnly,
        boolean failOpen
) {
    public AiConfigSnapshot {
        Objects.requireNonNull(mlMode, "mlMode");
        Objects.requireNonNull(modelVersion, "modelVersion");
        Objects.requireNonNull(featureSchemaVersion, "featureSchemaVersion");
        if (minimumConfidence < 0.0 || minimumConfidence > 1.0) {
            throw new IllegalArgumentException("minimumConfidence must be 0..1");
        }
    }

    /** Safe default: everything off, rules-only behaviour identical to the pre-AI engine. */
    public static AiConfigSnapshot off() {
        return new AiConfigSnapshot(false, MlMode.OFF, false, false,
                "none", FraudFeatureVector.SCHEMA_V1, 0, 0.70, true, true);
    }

    public AiConfigSnapshot withScoringConfigurationVersion(int version) {
        return new AiConfigSnapshot(mlEnabled, mlMode, analystEnabled, anomalyEnabled,
                modelVersion, featureSchemaVersion, version, minimumConfidence, reviewBandOnly, failOpen);
    }
}
