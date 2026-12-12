package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.model.Decision;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;

import java.util.List;

/** Score thresholds + on-rule-error policy (§7 step 6). */
public interface DecisionPolicy {
    Decision decide(int totalScore, List<RuleOutcome.Errored> errors);
}
