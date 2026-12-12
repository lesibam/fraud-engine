package com.druzod.fraud.engine.domain.model;

import java.util.List;
import java.util.Objects;

/** Structured analyst-facing summary produced by the (offline) analyst assistant. Never authoritative for a decision. */
public record FraudCaseSummary(
        String summary,
        List<String> suspiciousIndicators,
        List<String> supportingEvidence,
        List<String> limitations,
        String recommendedAnalystAction
) {
    public FraudCaseSummary {
        Objects.requireNonNull(summary, "summary");
        suspiciousIndicators = suspiciousIndicators == null ? List.of() : List.copyOf(suspiciousIndicators);
        supportingEvidence = supportingEvidence == null ? List.of() : List.copyOf(supportingEvidence);
        limitations = limitations == null ? List.of() : List.copyOf(limitations);
        recommendedAnalystAction = recommendedAnalystAction == null ? "" : recommendedAnalystAction;
    }
}
