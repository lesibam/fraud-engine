package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.model.AiConfigSnapshot;
import com.druzod.fraud.engine.domain.model.Decision;
import com.druzod.fraud.engine.domain.model.ModelScore;

import java.util.Objects;

/** See {@link DecisionAggregator} for the policy. Thresholds mirror DecisionPolicy's. */
public final class DefaultDecisionAggregator implements DecisionAggregator {

    private final int reviewThreshold;
    private final int blockThreshold;

    public DefaultDecisionAggregator(int reviewThreshold, int blockThreshold) {
        this.reviewThreshold = reviewThreshold;
        this.blockThreshold = blockThreshold;
    }

    @Override
    public Aggregated combine(int ruleScore, Decision rulesDecision, ModelScore modelScore, AiConfigSnapshot config) {
        Objects.requireNonNull(modelScore, "modelScore");
        Objects.requireNonNull(config, "config");
        int clamped = Math.max(0, Math.min(100, ruleScore));
        if (rulesDecision == Decision.BLOCK) {
            return new Aggregated(clamped, Decision.BLOCK); // deterministic hard block is never overridden
        }
        boolean inReviewBand = clamped >= reviewThreshold && clamped < blockThreshold;
        if (config.reviewBandOnly() && !inReviewBand) {
            return new Aggregated(clamped, rulesDecision);
        }
        if (modelScore.fraudProbability() < config.minimumConfidence()) {
            return new Aggregated(clamped, rulesDecision);
        }
        int combined = (int) Math.round(clamped * 0.6 + modelScore.fraudProbability() * 100.0 * 0.4);
        combined = Math.max(0, Math.min(100, combined));
        Decision decision = combined >= blockThreshold ? Decision.BLOCK
                : combined >= reviewThreshold ? Decision.REVIEW
                : Decision.ALLOW;
        return new Aggregated(combined, decision);
    }
}
