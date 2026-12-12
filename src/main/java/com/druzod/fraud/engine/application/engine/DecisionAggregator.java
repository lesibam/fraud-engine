package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.model.AiConfigSnapshot;
import com.druzod.fraud.engine.domain.model.Decision;
import com.druzod.fraud.engine.domain.model.ModelScore;

/**
 * Calibrated combination of deterministic rule score and ML probability (Stage 5).
 * Rules keep their blocking authority: a rules-BLOCK is never downgraded by ML.
 * Initial policy (must be validated against labeled outcomes before trusting ACTIVE):
 * combined = round(0.6 * ruleScore + 0.4 * probability * 100), applied only inside the
 * REVIEW band when reviewBandOnly is set; outside the band the rules decision stands.
 */
public interface DecisionAggregator {
    /** @return combined score 0..100 and the resulting decision */
    record Aggregated(int totalScore, Decision decision) {
    }

    Aggregated combine(int ruleScore, Decision rulesDecision, ModelScore modelScore, AiConfigSnapshot config);
}
