package com.druzod.fraud.engine.domain.model;

import com.druzod.fraud.engine.domain.rule.RuleId;

/**
 * Outcome-attributed performance for one rule over a window (Stage 1 reporting).
 * Attribution caveat: an evaluation can trigger several rules, so per-rule confirmed
 * rates are descriptive, not causal effectiveness.
 *
 * @param precision confirmed / (confirmed + legitimate); null when no labeled outcomes exist
 */
public record RuleOutcomePerformance(
        RuleId ruleId,
        long fired,
        long confirmedFraud,
        long legitimate,
        long inconclusive,
        Double precision
) {
}
