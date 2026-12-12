package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.rule.RuleId;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;

import java.util.List;
import java.util.Set;

public final class DefaultScoreAggregator implements ScoreAggregator {
    @Override
    public int totalScore(List<RuleOutcome> outcomes, Set<RuleId> activeRuleIds) {
        int sum = 0;
        for (RuleOutcome outcome : outcomes) {
            if (outcome instanceof RuleOutcome.Fired fired && activeRuleIds.contains(fired.ruleId())) {
                sum += fired.score();
            }
        }
        return Math.min(sum, 100);
    }
}
