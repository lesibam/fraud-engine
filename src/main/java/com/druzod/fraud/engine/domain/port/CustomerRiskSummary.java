package com.druzod.fraud.engine.domain.port;

import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.Decision;
import com.druzod.fraud.engine.domain.rule.RuleId;

import java.util.Map;

public record CustomerRiskSummary(
        CustomerId customerId, long transactionCount, long flaggedCount,
        int maxScore, double averageScore,
        Map<Decision, Long> decisionCounts, Map<RuleId, Long> topRules
) {
    public CustomerRiskSummary {
        decisionCounts = decisionCounts == null ? Map.of() : Map.copyOf(decisionCounts);
        topRules = topRules == null ? Map.of() : Map.copyOf(topRules);
    }
}
