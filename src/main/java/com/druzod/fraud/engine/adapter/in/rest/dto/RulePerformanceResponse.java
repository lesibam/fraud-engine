package com.druzod.fraud.engine.adapter.in.rest.dto;

import com.druzod.fraud.engine.domain.model.RuleOutcomePerformance;

public record RulePerformanceResponse(
        String ruleId,
        long fired,
        long confirmedFraud,
        long legitimate,
        long inconclusive,
        Double precision
) {
    public static RulePerformanceResponse from(RuleOutcomePerformance p) {
        return new RulePerformanceResponse(p.ruleId().value(), p.fired(), p.confirmedFraud(),
                p.legitimate(), p.inconclusive(), p.precision());
    }
}
