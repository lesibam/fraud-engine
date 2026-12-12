package com.druzod.fraud.engine.adapter.in.rest.dto;

import com.druzod.fraud.engine.application.dto.FeatureExportItem;
import com.druzod.fraud.engine.domain.model.Decision;
import com.druzod.fraud.engine.domain.model.FraudOutcome;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record FeatureExportItemResponse(
        UUID evaluationId,
        UUID transactionId,
        Decision decision,
        int ruleScore,
        FraudOutcome outcome,
        Instant eventTime,
        String featureSchemaVersion,
        Map<String, Double> features
) {
    public static FeatureExportItemResponse from(FeatureExportItem item) {
        return new FeatureExportItemResponse(item.evaluationId(), item.transactionId(), item.decision(),
                item.ruleScore(), item.outcome(), item.features().eventTime(),
                item.features().schemaVersion(), item.features().values());
    }
}
