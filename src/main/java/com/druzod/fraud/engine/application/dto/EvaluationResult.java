package com.druzod.fraud.engine.application.dto;

import com.druzod.fraud.engine.domain.model.Evaluation;

import java.util.Objects;
import java.util.Optional;

/** Result of EvaluateTransactionUseCase. ALREADY_PROCESSED carries no (new) evaluation. */
public record EvaluationResult(Optional<Evaluation> evaluation, Outcome outcome) {

    public enum Outcome { EVALUATED, ALREADY_PROCESSED }

    public EvaluationResult {
        Objects.requireNonNull(outcome, "outcome");
        evaluation = evaluation == null ? Optional.empty() : evaluation;
    }

    public static EvaluationResult evaluated(Evaluation evaluation) {
        return new EvaluationResult(Optional.of(evaluation), Outcome.EVALUATED);
    }

    public static EvaluationResult alreadyProcessed() {
        return new EvaluationResult(Optional.empty(), Outcome.ALREADY_PROCESSED);
    }

    public boolean isAlreadyProcessed() {
        return outcome == Outcome.ALREADY_PROCESSED;
    }
}
