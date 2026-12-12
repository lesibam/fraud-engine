package com.druzod.fraud.engine.adapter.in.rest.dto;

import com.druzod.fraud.engine.domain.model.FraudFlag;

import java.util.Map;

/** One fired-rule flag inside an {@link EvaluationResponse}. */
public record EvaluationFlagResponse(
        String ruleId,
        int ruleVersion,
        String severity,
        int score,
        String reason,
        Map<String, Object> evidence,
        boolean shadow
) {
    public static EvaluationFlagResponse from(FraudFlag flag) {
        return new EvaluationFlagResponse(
                flag.ruleId().value(), flag.ruleVersion(), flag.severity().name(),
                flag.score(), flag.reason(), flag.evidence(), flag.shadow());
    }
}
