package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.rule.RuleOutcome;

import java.util.List;
import java.util.Set;
import com.druzod.fraud.engine.domain.rule.RuleId;

/** Sums Fired scores from ACTIVE rules only, capped at 100 (§7 step 5). SHADOW excluded. */
public interface ScoreAggregator {
    int totalScore(List<RuleOutcome> outcomes, Set<RuleId> activeRuleIds);
}
