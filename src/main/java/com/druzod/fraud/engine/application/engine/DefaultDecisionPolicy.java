package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.model.Decision;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;

import java.util.List;

public final class DefaultDecisionPolicy implements DecisionPolicy {

    private final int reviewThreshold;
    private final int blockThreshold;
    private final ErrorPolicy onRuleError;
    private final java.util.Set<com.druzod.fraud.engine.domain.rule.RuleId> mandatoryBlockRuleIds;

    public DefaultDecisionPolicy(int reviewThreshold, int blockThreshold, ErrorPolicy onRuleError) {
        this(reviewThreshold, blockThreshold, onRuleError, java.util.Set.of());
    }

    /**
     * @param mandatoryBlockRuleIds ACTIVE firings of these rules force {@link Decision#BLOCK}
     *                              regardless of aggregate score (AUD-02 mandatory controls,
     *                              e.g. sanctions-grade list hits). Null/empty disables the path.
     */
    public DefaultDecisionPolicy(int reviewThreshold, int blockThreshold, ErrorPolicy onRuleError,
                                 java.util.Set<com.druzod.fraud.engine.domain.rule.RuleId> mandatoryBlockRuleIds) {
        this.reviewThreshold = reviewThreshold;
        this.blockThreshold = blockThreshold;
        this.onRuleError = onRuleError == null ? ErrorPolicy.FAIL_OPEN : onRuleError;
        this.mandatoryBlockRuleIds = mandatoryBlockRuleIds == null ? java.util.Set.of() : java.util.Set.copyOf(mandatoryBlockRuleIds);
    }

    @Override
    public Decision decide(int totalScore, List<RuleOutcome.Errored> errors) {
        return decide(totalScore, errors, List.of(), java.util.Set.of());
    }

    @Override
    public Decision decide(int totalScore, List<RuleOutcome.Errored> errors,
                            List<RuleOutcome> outcomes,
                            java.util.Set<com.druzod.fraud.engine.domain.rule.RuleId> activeRuleIds) {
        // AUD-02 mandatory controls first: a designated ACTIVE list hit hard-blocks
        // regardless of score (the matching flag in flags[] is the persisted rationale).
        if (!mandatoryBlockRuleIds.isEmpty() && outcomes != null && activeRuleIds != null) {
            for (RuleOutcome outcome : outcomes) {
                if (outcome instanceof RuleOutcome.Fired fired
                        && mandatoryBlockRuleIds.contains(fired.ruleId())
                        && activeRuleIds.contains(fired.ruleId())) {
                    return Decision.BLOCK;
                }
            }
        }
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
