package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.model.Decision;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;

import java.util.List;

public final class DefaultDecisionPolicy implements DecisionPolicy {

    private final int reviewThreshold;
    private final int blockThreshold;
    private final ErrorPolicy onRuleError;

    public DefaultDecisionPolicy(int reviewThreshold, int blockThreshold, ErrorPolicy onRuleError) {
        this.reviewThreshold = reviewThreshold;
        this.blockThreshold = blockThreshold;
        this.onRuleError = onRuleError == null ? ErrorPolicy.FAIL_OPEN : onRuleError;
    }

    @Override
    public Decision decide(int totalScore, List<RuleOutcome.Errored> errors) {
        Decision decision = totalScore >= blockThreshold ? Decision.BLOCK
                : totalScore >= reviewThreshold ? Decision.REVIEW
                : Decision.ALLOW;
        if (onRuleError == ErrorPolicy.FAIL_CLOSED && errors != null && !errors.isEmpty()
                && decision == Decision.ALLOW) {
            return Decision.REVIEW;
        }
        return decision;
    }
}
