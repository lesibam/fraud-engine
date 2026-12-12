package com.druzod.fraud.engine.domain.port;

import com.druzod.fraud.engine.domain.model.EvaluationOutcome;
import com.druzod.fraud.engine.domain.model.RuleOutcomePerformance;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Append-only outcome store (Stage 1). The adapter assigns id/recordedAt/version
 * (version = next per-evaluation sequence) inside the caller's transaction.
 */
public interface OutcomeRepositoryPort {
    EvaluationOutcome append(EvaluationOutcome outcome);

    /** Latest disposition for an evaluation, if any. */
    Optional<EvaluationOutcome> latestByEvaluationId(UUID evaluationId);

    /** Full disposition history, oldest first. */
    List<EvaluationOutcome> historyByEvaluationId(UUID evaluationId);

    /** Per-rule outcome-attributed counts over [from, to] on evaluation time. */
    List<RuleOutcomePerformance> rulePerformance(Instant from, Instant to);

    /**
     * Evaluations whose latest outcome is CONFIRMED_FRAUD or LEGITIMATE, with
     * evaluation time in [from, to], ordered by evaluation time. Outcome-first
     * lookup so feature export stays fast regardless of unlabeled volume.
     */
    List<com.druzod.fraud.engine.domain.model.LabeledEvaluationRef> findLabeledEvaluations(Instant from, Instant to, int limit);
}
