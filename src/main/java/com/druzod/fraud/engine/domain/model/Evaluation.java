package com.druzod.fraud.engine.domain.model;

import com.druzod.fraud.engine.domain.rule.RuleOutcome;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * The explainable result of evaluating one transaction under one ruleset version.
 *
 * @param totalScore 0–100, ACTIVE rules only
 * @param flags fired rules, ACTIVE and SHADOW
 */
public record Evaluation(
        EvaluationId id,
        TransactionId transactionId,
        CustomerId customerId,
        RulesetVersion rulesetVersion,
        Decision decision,
        int totalScore,
        List<FraudFlag> flags,
        List<RuleOutcome.Errored> errors,
        Instant evaluatedAt,
        long durationMillis
) {
    public Evaluation {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(transactionId, "transactionId");
        Objects.requireNonNull(customerId, "customerId");
        Objects.requireNonNull(rulesetVersion, "rulesetVersion");
        Objects.requireNonNull(decision, "decision");
        Objects.requireNonNull(flags, "flags");
        Objects.requireNonNull(errors, "errors");
        Objects.requireNonNull(evaluatedAt, "evaluatedAt");
        if (totalScore < 0 || totalScore > 100) {
            throw new IllegalArgumentException("totalScore must be 0..100");
        }
        flags = List.copyOf(flags);
        errors = List.copyOf(errors);
    }

    public boolean isFlagged() {
        return !flags.isEmpty();
    }
}
