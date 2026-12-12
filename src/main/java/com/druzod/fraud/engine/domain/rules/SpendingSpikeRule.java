package com.druzod.fraud.engine.domain.rules;

import com.druzod.fraud.engine.domain.model.Money;
import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.rule.FraudRule;
import com.druzod.fraud.engine.domain.rule.RuleContext;
import com.druzod.fraud.engine.domain.rule.RuleId;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;
import com.druzod.fraud.engine.domain.rule.Signal;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import java.util.Set;

/**
 * Rule 5 — spending-spike (HIGH, 30). Fires when the amount strictly exceeds
 * {@code multiplier × medianAmount(window)}. Insufficient history
 * (empty median, or fewer than {@code minHistoryCount} transactions in window) → NotFired.
 */
public final class SpendingSpikeRule implements FraudRule {

    private static final RuleId ID = new RuleId("spending-spike");

    @Override public RuleId id() { return ID; }
    @Override public int version() { return 1; }
    @Override public Set<Signal> requiredSignals() { return Set.of(Signal.BASELINE_STATS); }

    @Override
    public RuleOutcome evaluate(RuleContext ctx) {
        var window = ctx.parameters().duration("window");
        var multiplier = ctx.parameters().decimal("multiplier");
        var minHistoryCount = ctx.parameters().integer("minHistoryCount");

        if (ctx.history().isEmpty()) {
            return new RuleOutcome.NotFired(ID, version());
        }
        var median = ctx.history().medianAmount(window);
        long historyCount = ctx.history().countWithin(window);
        if (median.isEmpty() || historyCount < minHistoryCount) {
            return new RuleOutcome.NotFired(ID, version());
        }

        Money medianMoney = median.get();
        BigDecimal thresholdAmount = medianMoney.amount().multiply(multiplier)
                .setScale(4, RoundingMode.HALF_UP);
        Money threshold = new Money(thresholdAmount, medianMoney.currency());
        if (!ctx.transaction().amount().isGreaterThan(threshold)) {
            return new RuleOutcome.NotFired(ID, version());
        }

        String amountString = ctx.transaction().amount().amount().toPlainString();
        return new RuleOutcome.Fired(
                ID, version(), Severity.HIGH, 30,
                "Amount %s %s exceeds %s times the median of %s %s."
                        .formatted(amountString,
                                ctx.transaction().amount().currency(),
                                multiplier.toPlainString(),
                                medianMoney.amount().toPlainString(), medianMoney.currency()),
                Map.of(
                        "amount", amountString,
                        "median_amount", medianMoney.amount().toPlainString(),
                        "multiplier", multiplier.toPlainString(),
                        "threshold_amount", threshold.amount().toPlainString(),
                        "currency", medianMoney.currency(),
                        "window", window.toString(),
                        "history_count", historyCount,
                        "min_history_count", minHistoryCount)
        );
    }
}
