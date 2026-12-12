package com.druzod.fraud.engine.application.dto;

import com.druzod.fraud.engine.domain.model.MlMode;

/**
 * Partial AI configuration update: null fields keep the current snapshot value.
 * Rollback = issue an update carrying the previous snapshot's values.
 */
public record AiConfigUpdateCommand(
        Boolean mlEnabled,
        MlMode mlMode,
        Boolean analystEnabled,
        Boolean anomalyEnabled,
        String modelVersion,
        Double minimumConfidence,
        Boolean reviewBandOnly,
        Boolean failOpen,
        String actor
) {
}
