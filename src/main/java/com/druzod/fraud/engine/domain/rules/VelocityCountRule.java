package com.druzod.fraud.engine.domain.rules;

import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.rule.FraudRule;
import com.druzod.fraud.engine.domain.rule.RuleContext;
import com.druzod.fraud.engine.domain.rule.RuleId;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;
import com.druzod.fraud.engine.domain.rule.Signal;

import java.util.Map;
import java.util.Set;

/** Rule 2 — velocity-count (MEDIUM, 25). Fires when count in window (incl. subject, +1) exceeds maxCount. */
public final class VelocityCountRule implements FraudRule {

    private static final RuleId ID = new RuleId("velocity-count");

    @Override public RuleId id() { return ID; }
    @Override public int version() { return 1; }
    @Override public Set<Signal> requiredSignals() { return Set.of(Signal.RECENT_TRANSACTIONS); }

    @Override
    public RuleOutcome evaluate(RuleContext ctx) {
        var window = ctx.parameters().duration("window");
        var maxCount = ctx.parameters().integer("maxCount");

        if (ctx.history().isEmpty()) {
            return new RuleOutcome.NotFired(ID, version());
        }

        // +1 counts the subject transaction itself.
        long count = ctx.history().countWithin(window) + 1;
        if (count <= maxCount) {
            return new RuleOutcome.NotFired(ID, version());
        }

        return new RuleOutcome.Fired(
                ID, version(), Severity.MEDIUM, 25,
                "%d transactions in %s, limit is %d.".formatted(count, window, maxCount),
                Map.of("count", count, "max_count", maxCount, "window", window.toString())
        );
    }
}
