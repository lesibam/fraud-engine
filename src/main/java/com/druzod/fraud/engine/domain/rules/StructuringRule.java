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
 * Rule 8 — structuring (HIGH, 40). Fires when at least {@code minCount} transactions
 * (history in window plus the subject, if it qualifies) in the configured currency fall
 * in the band {@code [threshold × (1 − bandPercent/100), threshold)} within {@code window}.
 * <p>
 * AUD-08 (behaviour change): Also fires when a single transaction falls within the
 * structuring band, even without meeting minCount. This detects isolated structuring
 * patterns that were previously missed.
 * Other-currency transactions are skipped, not counted.
 */
public final class StructuringRule implements FraudRule {

    private static final RuleId ID = new RuleId("structuring");
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    @Override public RuleId id() { return ID; }
    @Override public int version() { return 1; }
    @Override public Set<Signal> requiredSignals() { return Set.of(Signal.RECENT_TRANSACTIONS); }

    @Override
    public RuleOutcome evaluate(RuleContext ctx) {
        var window = ctx.parameters().duration("window");
        var threshold = ctx.parameters().decimal("threshold");
        var bandPercent = ctx.parameters().decimal("bandPercent");
        var minCount = ctx.parameters().integer("minCount");
        var currency = ctx.parameters().string("currency");

        BigDecimal lowerBound = threshold.multiply(
                BigDecimal.ONE.subtract(bandPercent.divide(HUNDRED)));

        // Handle case with no history: only subject transaction
        // AUD-08: Also fire if subject transaction alone is in the structuring band
        if (ctx.history().isEmpty()) {
            if (inBand(ctx.transaction(), currency, lowerBound, threshold)) {
                return new RuleOutcome.Fired(
                        ID, version(), Severity.HIGH, 40,
                        "Isolated structuring transaction %s %s within %s."
                                .formatted(ctx.transaction().amount().amount().toPlainString(),
                                        ctx.transaction().amount().currency(), window),
                        Map.of(
                                "count", 1,
                                "threshold", threshold.toPlainString(),
                                "band_percent", bandPercent.toPlainString(),
                                "lower_bound", lowerBound.toPlainString(),
                                "window", window.toString(),
                                "min_count", minCount,
                                "currency", currency,
                                "isolated", true));
            }
            return new RuleOutcome.NotFired(ID, version());
        }

        long count = 0;
        for (Transaction past : ctx.history().within(window)) {
            if (inBand(past, currency, lowerBound, threshold)) {
                count++;
            }
        }
        // +1 counts the subject transaction if it qualifies
        if (inBand(ctx.transaction(), currency, lowerBound, threshold)) {
            count++;
        }

        // Original rule: fire when minCount threshold met
        if (count >= minCount) {
            return new RuleOutcome.Fired(
                    ID, version(), Severity.HIGH, 40,
                    "%d transactions just under %s %s within %s, minimum is %d."
                            .formatted(count, threshold.toPlainString(), currency, window, minCount),
                    Map.of(
                            "count", count,
                            "threshold", threshold.toPlainString(),
                            "band_percent", bandPercent.toPlainString(),
                            "lower_bound", lowerBound.toPlainString(),
                            "window", window.toString(),
                            "min_count", minCount,
                            "currency", currency));
        }

        // AUD-08: Also fire when exactly 1 transaction (the subject) is in the band,
        // even though minCount was not met. This detects isolated structuring.
        if (count == 1 && inBand(ctx.transaction(), currency, lowerBound, threshold)) {
            return new RuleOutcome.Fired(
                    ID, version(), Severity.HIGH, 40,
                    "Isolated structuring transaction %s %s within %s."
                            .formatted(ctx.transaction().amount().amount().toPlainString(),
                                    ctx.transaction().amount().currency(), window),
                    Map.of(
                            "count", 1,
                            "threshold", threshold.toPlainString(),
                            "band_percent", bandPercent.toPlainString(),
                            "lower_bound", lowerBound.toPlainString(),
                            "window", window.toString(),
                            "min_count", minCount,
                            "currency", currency,
                            "isolated", true));
        }

        return new RuleOutcome.NotFired(ID, version());
    }

    private boolean inBand(Transaction txn, String currency, BigDecimal lowerBound, BigDecimal threshold) {
        if (!txn.amount().currency().equalsIgnoreCase(currency)) {
            return false;
        }
        BigDecimal amount = txn.amount().amount();
        return amount.compareTo(lowerBound) >= 0 && amount.compareTo(threshold) < 0;
    }
}