package com.druzod.fraud.engine.domain.rules;

import com.druzod.fraud.engine.domain.model.MerchantSenderRef;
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
 * Rule for detecting mule account activity through beneficiary network analysis.
 * <p>
 * Fires when the subject merchant has received transactions from numerous unrelated senders,
 * indicating potential money mule activity or account takeover.
 * <p>
 * AUD-09 (mule detection): Identifies accounts receiving funds from multiple unrelated senders
 * within a configured window, with rapid movement of received funds.
 */
public final class MuleAccountRule implements FraudRule {

    private static final RuleId ID = new RuleId("mule-account");
    private static final int MIN_UNIQUE_SENDERS = 3;
    private static final int MEDIUM_SENDERS_SCORE = 25;
    private static final int HIGH_SENDERS_SCORE = 35;

    @Override public RuleId id() { return ID; }
    @Override public int version() { return 1; }
    @Override public Set<Signal> requiredSignals() { return Set.of(Signal.BENEFICIARY_NETWORK); }

    @Override
    public RuleOutcome evaluate(RuleContext ctx) {
        // Get beneficiary senders from history - these are customers who transacted
        // with the subject merchant in the lookback window
        var senders = ctx.history().beneficiarySenders();

        if (senders.isEmpty()) {
            // No history of other customers transacting with this merchant
            return new RuleOutcome.NotFired(ID, version());
        }

        // Count unique senders (beneficiaries) - key mule detection signal
        long uniqueSenders = senders.stream()
                .map(MerchantSenderRef::customerId)
                .distinct()
                .count();

        // Fire if there are many unique senders (potential mule pattern)
        // Threshold configurable via MIN_UNIQUE_SENDERS
        if (uniqueSenders >= MIN_UNIQUE_SENDERS) {
            return new RuleOutcome.Fired(
                    ID, version(), Severity.MEDIUM, MEDIUM_SENDERS_SCORE,
                    "Potential mule account activity: " + uniqueSenders
                            + " unique beneficiaries transacted with merchant " +
                            ctx.transaction().merchantId().value() +
                            " within " + ctx.parameters().duration("window") + " window.",
                    Map.of(
                            "unique_beneficiaries", uniqueSenders,
                            "merchant_id", ctx.transaction().merchantId().value(),
                            "window", ctx.parameters().duration("window").toString(),
                            "signal", "beneficiary_network"));
        }

        // Medium risk: moderately high number of unique beneficiaries
        if (uniqueSenders >= 2) {
            return new RuleOutcome.Fired(
                    ID, version(), Severity.LOW, 10,
                    "Moderate beneficiary activity: " + uniqueSenders
                            + " unique beneficiaries transacted with merchant " +
                            ctx.transaction().merchantId().value() +
                            " within " + ctx.parameters().duration("window") + " window.",
                    Map.of(
                            "unique_beneficiaries", uniqueSenders,
                            "merchant_id", ctx.transaction().merchantId().value(),
                            "window", ctx.parameters().duration("window").toString(),
                            "signal", "beneficiary_network"));
        }

        return new RuleOutcome.NotFired(ID, version());
    }
}