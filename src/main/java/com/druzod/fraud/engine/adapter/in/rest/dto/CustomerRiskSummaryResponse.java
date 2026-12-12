package com.druzod.fraud.engine.adapter.in.rest.dto;

import com.druzod.fraud.engine.domain.port.CustomerRiskSummary;

import java.util.Map;
import java.util.stream.Collectors;

/** REST view of {@link CustomerRiskSummary}; enum/map keys are flattened to strings. */
public record CustomerRiskSummaryResponse(
        String customerId,
        long transactionCount,
        long flaggedCount,
        int maxScore,
        double averageScore,
        Map<String, Long> decisionCounts,
        Map<String, Long> topRules,
        String window
) {
    public static CustomerRiskSummaryResponse from(CustomerRiskSummary summary, String window) {
        return new CustomerRiskSummaryResponse(
                summary.customerId().value(),
                summary.transactionCount(),
                summary.flaggedCount(),
                summary.maxScore(),
                summary.averageScore(),
                summary.decisionCounts().entrySet().stream()
                        .collect(Collectors.toMap(e -> e.getKey().name(), Map.Entry::getValue)),
                summary.topRules().entrySet().stream()
                        .collect(Collectors.toMap(e -> e.getKey().value(), Map.Entry::getValue)),
                window);
    }
}
