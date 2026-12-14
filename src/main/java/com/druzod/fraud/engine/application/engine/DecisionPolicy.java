package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.model.Decision;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;

import java.util.List;

/** Score thresholds + on-rule-error policy (§7 step 6). */
public interface DecisionPolicy {
    Decision decide(int totalScore, List<RuleOutcome.Errored> errors);

    /**
     * AUD-02: outcome-aware decision. Default delegates to {@link #decide(int, List)} so
     * existing implementations are unaffected; the default policy overrides this to apply
     * the mandatory-block rule set. {@code activeRuleIds} contains only ACTIVE-mode rules,
     * so SHADOW firings can never trigger a mandatory block.
     */
    default Decision decide(int totalScore, List<RuleOutcome.Errored> errors,
                            List<RuleOutcome> outcomes, java.util.Set<com.druzod.fraud.engine.domain.rule.RuleId> activeRuleIds) {
        return decide(totalScore, errors);
    }
}
