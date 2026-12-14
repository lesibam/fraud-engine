package com.druzod.fraud.engine.domain.rules;

import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.rule.FraudRule;
import com.druzod.fraud.engine.domain.rule.RuleContext;
import com.druzod.fraud.engine.domain.rule.RuleId;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;
import com.druzod.fraud.engine.domain.rule.Signal;

import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Rule 4 — impossible-travel (CRITICAL, 45). Fires when the country changes from the
 * previous transaction and the elapsed event time is less than {@code minTravelTime}
 * (including zero/negative elapsed from overlapping events).
 *
 * <p>AUD-07 (behaviour change): {@code exemptCountries} is a <em>regional zone</em> —
 * the rule is exempt only when **both** endpoints are in the zone (e.g. ZA→LS). The
 * previous either-side exemption made ZA→US unfireable; that blind spot is closed.
 */
public final class ImpossibleTravelRule implements FraudRule {

    private static final RuleId ID = new RuleId("impossible-travel");

    @Override public RuleId id() { return ID; }
    @Override public int version() { return 1; }
    @Override public Set<Signal> requiredSignals() { return Set.of(Signal.LAST_LOCATION); }

    @Override
    public RuleOutcome evaluate(RuleContext ctx) {
        var minTravelTime = ctx.parameters().duration("minTravelTime");
        Set<String> exempt = ctx.parameters().stringSet("exemptCountries").stream()
                .map(s -> s.toUpperCase(Locale.ROOT))
                .collect(Collectors.toSet());

        var previous = ctx.history().previousTransaction();
        if (previous.isEmpty()) {
            return new RuleOutcome.NotFired(ID, version());
        }
        var prev = previous.get();
        var txn = ctx.transaction();

        if (exempt.contains(prev.country().value()) && exempt.contains(txn.country().value())) {
            return new RuleOutcome.NotFired(ID, version());
        }
        if (prev.country().equals(txn.country())) {
            return new RuleOutcome.NotFired(ID, version());
        }

        Duration elapsed = Duration.between(prev.occurredAt(), txn.occurredAt());
        if (elapsed.compareTo(minTravelTime) >= 0) {
            return new RuleOutcome.NotFired(ID, version());
        }

        return new RuleOutcome.Fired(
                ID, version(), Severity.CRITICAL, 45,
                "Country changed from %s to %s in %s, faster than the minimum travel time of %s."
                        .formatted(prev.country().value(), txn.country().value(), elapsed, minTravelTime),
                Map.of(
                        "prev_country", prev.country().value(),
                        "prev_at", prev.occurredAt().toString(),
                        "elapsed", elapsed.toString(),
                        "current_country", txn.country().value(),
                        "country", txn.country().value(),
                        "min_travel_time", minTravelTime.toString())
        );
    }
}
