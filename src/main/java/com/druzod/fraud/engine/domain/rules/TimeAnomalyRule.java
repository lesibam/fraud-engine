package com.druzod.fraud.engine.domain.rules;

import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.model.Transaction;
import com.druzod.fraud.engine.domain.rule.FraudRule;
import com.druzod.fraud.engine.domain.rule.RuleContext;
import com.druzod.fraud.engine.domain.rule.RuleId;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;
import com.druzod.fraud.engine.domain.rule.Signal;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

/**
 * Rule for detecting time-of-day behavioral anomalies.
 * <p>
 * Fires when a transaction occurs outside the customer's habitual trading hours.
 * <p>
 * AUD-10 (behaviour change): Detects transactions at unusual times that deviate
 * from a customer's normal patterns. This can indicate account takeover, stolen
 * credentials, or coerced transactions.
 * <p>
 * Note: This rule requires the BASELINE_STATS signal to be loaded, which provides
 * the customer's habitual hours. The FeatureExtractor already computes the
 * hour_deviation feature for ML, and this rule makes that detection available
 * at the rule-based level.
 */
public final class TimeAnomalyRule implements FraudRule {

    private static final RuleId ID = new RuleId("time-anomaly");
    private static final int ANOMALY_SCORE = 30;
    private static final int HIGH_RISK_HOURS_WEIGHT = 2;

    @Override public RuleId id() { return ID; }
    @Override public int version() { return 1; }
    @Override public Set<Signal> requiredSignals() { return Set.of(Signal.BASELINE_STATS); }

    @Override
    public RuleOutcome evaluate(RuleContext ctx) {
        // Get the customer's habitual hours from history
        var habitualHours = ctx.history().habitualHours();

        if (habitualHours.isEmpty()) {
            // No history available - cannot determine habitual patterns
            return new RuleOutcome.NotFired(ID, version());
        }

        // Get the current transaction's hour in UTC
        int transactionHour = ctx.transaction().occurredAt()
                .atOffset(java.time.ZoneOffset.UTC)
                .getHour();

        // Check if the transaction occurs outside habitual hours
        boolean isAnomaly = !habitualHours.contains(transactionHour);

        if (isAnomaly) {
            // Calculate how unusual this is - hours outside the normal range
            // Find the gap between habitual hours
            int minHabitual = habitualHours.stream().min(Integer::compare).orElse(0);
            int maxHabitual = habitualHours.stream().max(Integer::compare).orElse(23);

            // Determine anomaly severity based on how far outside habitual hours
            int anomalyScore = ANOMALY_SCORE;

            // If transaction is in "high risk" hours (night/early morning) outside habitual pattern
            // Night hours: 00:00-05:00 and 22:00-23:59
            boolean isNightHour = transactionHour >= 0 && transactionHour <= 5
                    || transactionHour >= 22 && transactionHour <= 23;

            if (isNightHour && !habitualHours.contains(transactionHour)) {
                anomalyScore = 40; // Higher score for night-time anomalies
            }

            return new RuleOutcome.Fired(
                    ID, version(), Severity.MEDIUM, anomalyScore,
                    "Time anomaly: transaction at " + transactionHour + ":00 UTC "
                            + (isNightHour ? "(night hour) " : "")
                            + "is outside customer's habitual trading hours. "
                            + "Habitual hours range: " + minHabitual + ":00 - " + maxHabitual + ":00 UTC.",
                    Map.of(
                            "transaction_hour", transactionHour,
                            "habitual_hours", habitualHours.size(),
                            "min_habitual_hour", minHabitual,
                            "max_habitual_hour", maxHabitual,
                            "is_night_hour", isNightHour,
                            "hour_deviation", 1.0,
                            "signal", "baseline_stats"));
        }

        // Transaction within habitual hours - normal behavior
        return new RuleOutcome.NotFired(ID, version());
    }
}