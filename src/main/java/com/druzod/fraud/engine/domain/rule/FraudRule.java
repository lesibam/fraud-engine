package com.druzod.fraud.engine.domain.rule;

import java.util.Set;

/**
 * A fraud rule. Implementations MUST be stateless, thread-safe and side-effect free (D1).
 * Forbidden inside {@link #evaluate}: I/O, {@code Instant.now}, random, mutable static state, logging.
 * Rules receive time only via {@code RuleContext.transaction().occurredAt()} (D5).
 * Insufficient history must yield {@code NotFired}, never a guess and never a throw for missing data;
 * throwing is reserved for genuinely broken configuration (e.g. missing parameter), which the
 * engine records as {@code Errored} (D3).
 */
public interface FraudRule {
    RuleId id();

    /** Bump whenever evaluation semantics change. Stored on every outcome. */
    int version();

    /** Signals this rule needs; the engine loads the union across enabled rules, once (D2). */
    Set<Signal> requiredSignals();

    RuleOutcome evaluate(RuleContext context);
}
