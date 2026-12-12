package com.druzod.fraud.engine.domain.rules;

import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.rule.FraudRule;
import com.druzod.fraud.engine.domain.rule.RuleContext;
import com.druzod.fraud.engine.domain.rule.RuleId;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;
import com.druzod.fraud.engine.domain.rule.Signal;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Rule 7 — blocklist (CRITICAL, 60). No signals. Fires when the merchant, country,
 * or merchant category code is in the configured {@code merchants}/{@code countries}/{@code mccs} sets.
 * Evidence names the matching list via {@code matched_on} (merchant|country|mcc) and the matched value.
 */
public final class BlocklistRule implements FraudRule {

    private static final RuleId ID = new RuleId("blocklist");

    @Override public RuleId id() { return ID; }
    @Override public int version() { return 1; }
    @Override public Set<Signal> requiredSignals() { return Set.of(); }

    @Override
    public RuleOutcome evaluate(RuleContext ctx) {
        var merchants = ctx.parameters().stringSet("merchants");
        Set<String> countries = ctx.parameters().stringSet("countries").stream()
                .map(s -> s.toUpperCase(Locale.ROOT))
                .collect(Collectors.toSet());
        var mccs = ctx.parameters().stringSet("mccs");

        var txn = ctx.transaction();
        String matchedOn = null;
        String matched = null;
        if (merchants.contains(txn.merchantId().value())) {
            matchedOn = "merchant";
            matched = txn.merchantId().value();
        } else if (countries.contains(txn.country().value().toUpperCase(Locale.ROOT))) {
            matchedOn = "country";
            matched = txn.country().value();
        } else if (mccs.contains(txn.merchantCategoryCode())) {
            matchedOn = "mcc";
            matched = txn.merchantCategoryCode();
        }

        if (matchedOn == null) {
            return new RuleOutcome.NotFired(ID, version());
        }

        return new RuleOutcome.Fired(
                ID, version(), Severity.CRITICAL, 60,
                "Transaction matched the %s blocklist on %s."
                        .formatted(matchedOn, matched),
                Map.of(
                        "matched_on", matchedOn,
                        "matched", matched,
                        "merchant_id", txn.merchantId().value(),
                        "country", txn.country().value(),
                        "merchant_category_code", txn.merchantCategoryCode())
        );
    }
}
