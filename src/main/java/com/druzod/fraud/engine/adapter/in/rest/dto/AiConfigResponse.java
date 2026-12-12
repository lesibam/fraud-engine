package com.druzod.fraud.engine.adapter.in.rest.dto;

import com.druzod.fraud.engine.domain.model.AiConfigSnapshot;
import com.druzod.fraud.engine.domain.model.MlMode;

public record AiConfigResponse(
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
    public static AiConfigResponse from(AiConfigSnapshot s) {
        return new AiConfigResponse(s.mlEnabled(), s.mlMode(), s.analystEnabled(), s.anomalyEnabled(),
                s.modelVersion(), s.featureSchemaVersion(), s.scoringConfigurationVersion(),
                s.minimumConfidence(), s.reviewBandOnly(), s.failOpen());
    }
}
