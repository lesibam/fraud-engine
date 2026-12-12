package com.druzod.fraud.engine.adapter.in.rest.dto;

import com.druzod.fraud.engine.domain.model.Evaluation;

import java.time.Instant;
import java.util.List;

/**
 * REST response for an evaluation. Mapped explicitly from the domain {@link Evaluation};
 * the domain record itself never crosses the HTTP boundary (§8).
 *
 * <p>For {@code ALREADY_PROCESSED} with no retrievable evaluation, evaluation-specific
 * fields are null/empty and {@code outcome} carries the use-case outcome.
 * POST /evaluations returns <b>200</b> (not 201): evaluation is synchronous and the
 * resource is the evaluation result for an (idempotency-keyed) transaction, possibly
 * already processed; 200 uniformly covers evaluated and already-processed.
 */
public record EvaluationResponse(
        String evaluationId,
        String transactionId,
        String customerId,
        String rulesetVersion,
        String decision,
        int totalScore,
        List<EvaluationFlagResponse> flags,
        List<RuleErrorResponse> errors,
        Instant evaluatedAt,
        long durationMillis,
        String outcome
) {
    public static EvaluationResponse from(Evaluation evaluation, String outcome) {
        return new EvaluationResponse(
                evaluation.id().value().toString(),
                evaluation.transactionId().value().toString(),
                evaluation.customerId().value(),
                evaluation.rulesetVersion().value(),
                evaluation.decision().name(),
                evaluation.totalScore(),
                evaluation.flags().stream().map(EvaluationFlagResponse::from).toList(),
                evaluation.errors().stream().map(RuleErrorResponse::from).toList(),
                evaluation.evaluatedAt(),
                evaluation.durationMillis(),
                outcome
        );
    }

    public static EvaluationResponse alreadyProcessed(String transactionId) {
        return new EvaluationResponse(null, transactionId, null, null, null, 0,
                List.of(), List.of(), null, 0L, "ALREADY_PROCESSED");
    }
}
