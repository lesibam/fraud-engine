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
 * Rule 6 — new-merchant-high-value (MEDIUM, 20). Fires when the customer has never
 * transacted with this merchant and the amount is at or above {@code minAmount}
 * (in the configured {@code currency}). Empty history → NotFired (authoring rule 4).
 */
public final class NewMerchantHighValueRule implements FraudRule {

    private static final RuleId ID = new RuleId("new-merchant-high-value");

    @Override public RuleId id() { return ID; }
    @Override public int version() { return 1; }
    @Override public Set<Signal> requiredSignals() { return Set.of(Signal.MERCHANT_HISTORY); }

    @Override
    public RuleOutcome evaluate(RuleContext ctx) {
        var minAmount = ctx.parameters().decimal("minAmount");
        var currency = ctx.parameters().string("currency");

        if (ctx.history().isEmpty()) {
            return new RuleOutcome.NotFired(ID, version());
        }

        var txn = ctx.transaction();
        Money floor = new Money(minAmount, currency);
        if (ctx.history().hasTransactedWith(txn.merchantId())
                || !txn.amount().isGreaterThanOrEqualTo(floor)) {
            return new RuleOutcome.NotFired(ID, version());
        }

        return new RuleOutcome.Fired(
                ID, version(), Severity.MEDIUM, 20,
                "First transaction with merchant %s is %s %s, at or above the %s %s floor."
                        .formatted(txn.merchantId().value(),
                                txn.amount().amount().toPlainString(), txn.amount().currency(),
                                floor.amount().toPlainString(), currency),
                Map.of(
                        "amount", txn.amount().amount().toPlainString(),
                        "min_amount", floor.amount().toPlainString(),
                        "merchant_id", txn.merchantId().value(),
                        "currency", currency)
        );
    }
}
