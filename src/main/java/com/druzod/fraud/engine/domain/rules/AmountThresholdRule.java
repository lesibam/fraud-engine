package com.druzod.fraud.engine.domain.rules;

import com.druzod.fraud.engine.domain.model.Money;
import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.rule.FraudRule;
import com.druzod.fraud.engine.domain.rule.RuleContext;
import com.druzod.fraud.engine.domain.rule.RuleEvaluationException;
import com.druzod.fraud.engine.domain.rule.RuleId;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;
import com.druzod.fraud.engine.domain.rule.Signal;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

/**
 * Rule 1 — amount-threshold (HIGH, 35). No signals.
 *
 * <p>Fires when the transaction amount strictly exceeds the configured per-currency
 * ceiling. Params (defaults in §6): {@code {"thresholds":{"ZAR":25000,"USD":1500,"EUR":1400},"default":1500}}.
 *
 * <p>Expected {@code RuleParameters} semantics for the nested {@code thresholds} map (Phase 3
 * implementation must match): {@code orElse("thresholds", null)} returns the raw stored value
 * cast to the requested type — i.e. a {@code Map<String,Object>} whose values may be
 * {@code Number} or numeric {@code String} (JSONB numbers arrive as Integer/BigDecimal).
 * If there is no usable map, or the map has no entry for the transaction currency, the flat
 * {@code default} parameter is used via {@code decimal("default")} (which throws
 * {@link RuleEvaluationException} if absent/mistyped, surfacing as Errored).
 */
public final class AmountThresholdRule implements FraudRule {

    private static final RuleId ID = new RuleId("amount-threshold");

    @Override public RuleId id() { return ID; }
    @Override public int version() { return 1; }
    @Override public Set<Signal> requiredSignals() { return Set.of(); }

    @Override
    public RuleOutcome evaluate(RuleContext ctx) {
        var txn = ctx.transaction();
        BigDecimal threshold = resolveThreshold(ctx, txn.amount().currency());
        Money ceiling = new Money(threshold, txn.amount().currency());
        if (!txn.amount().isGreaterThan(ceiling)) {
            return new RuleOutcome.NotFired(ID, version());
        }
        return new RuleOutcome.Fired(
                ID, version(), Severity.HIGH, 35,
                "Amount %s %s exceeds the %s threshold of %s."
                        .formatted(txn.amount().amount().toPlainString(), txn.amount().currency(),
                                txn.amount().currency(), threshold.toPlainString()),
                Map.of(
                        "amount", txn.amount().amount().toPlainString(),
                        "currency", txn.amount().currency(),
                        "threshold", threshold.toPlainString())
        );
    }

    private BigDecimal resolveThreshold(RuleContext ctx, String currency) {
        Object raw = ctx.parameters().orElse("thresholds", null);
        if (raw instanceof Map<?, ?> thresholds) {
            Object value = thresholds.get(currency);
            if (value != null) {
                return toDecimal(value);
            }
        }
        return ctx.parameters().decimal("default");
    }

    private BigDecimal toDecimal(Object value) {
        if (value instanceof BigDecimal bd) {
            return bd;
        }
        if (value instanceof Number number) {
            return new BigDecimal(number.toString());
        }
        if (value instanceof String s) {
            try {
                return new BigDecimal(s);
            } catch (NumberFormatException e) {
                throw new RuleEvaluationException("threshold value is not numeric: %s".formatted(s), e);
            }
        }
        throw new RuleEvaluationException("threshold value has unexpected type: %s".formatted(value.getClass().getName()));
    }
}
