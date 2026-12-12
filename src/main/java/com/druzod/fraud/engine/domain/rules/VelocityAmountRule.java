package com.druzod.fraud.engine.domain.rules;

import com.druzod.fraud.engine.domain.model.Money;
import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.rule.FraudRule;
import com.druzod.fraud.engine.domain.rule.RuleContext;
import com.druzod.fraud.engine.domain.rule.RuleId;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;
import com.druzod.fraud.engine.domain.rule.Signal;

import java.util.Map;
import java.util.Set;

/**
 * Rule 3 — velocity-amount (HIGH, 30). Sum of history in window plus the subject
 * amount must strictly exceed {@code maxAmount} (in the configured {@code currency}).
 * Currency mismatch propagates from {@link Money} guards as Errored (§6 authoring rule 5).
 */
public final class VelocityAmountRule implements FraudRule {

    private static final RuleId ID = new RuleId("velocity-amount");

    @Override public RuleId id() { return ID; }
    @Override public int version() { return 1; }
    @Override public Set<Signal> requiredSignals() { return Set.of(Signal.RECENT_TRANSACTIONS); }

    @Override
    public RuleOutcome evaluate(RuleContext ctx) {
        var window = ctx.parameters().duration("window");
        var maxAmount = ctx.parameters().decimal("maxAmount");
        var currency = ctx.parameters().string("currency");

        if (ctx.history().isEmpty()) {
            return new RuleOutcome.NotFired(ID, version());
        }

        // + subject transaction.
        Money total = ctx.history().sumWithin(window).plus(ctx.transaction().amount());
        Money ceiling = new Money(maxAmount, currency);
        if (!total.isGreaterThan(ceiling)) {
            return new RuleOutcome.NotFired(ID, version());
        }

        return new RuleOutcome.Fired(
                ID, version(), Severity.HIGH, 30,
                "Total %s %s in %s exceeds the limit of %s %s."
                        .formatted(total.amount().toPlainString(), total.currency(), window,
                                ceiling.amount().toPlainString(), currency),
                Map.of(
                        "total_amount", total.amount().toPlainString(),
                        "max_amount", ceiling.amount().toPlainString(),
                        "currency", currency,
                        "window", window.toString())
        );
    }
}
