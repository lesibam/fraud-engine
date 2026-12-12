package com.druzod.fraud.engine.application.usecase;

import com.druzod.fraud.engine.application.dto.RecordOutcomeCommand;
import com.druzod.fraud.engine.domain.model.EvaluationOutcome;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RecordOutcomeUseCase {
    /** Appends a disposition (or returns the existing identical one). Throws NoSuchElementException if the evaluation doesn't exist. */
    EvaluationOutcome record(RecordOutcomeCommand command);

    Optional<EvaluationOutcome> latest(UUID evaluationId);

    List<EvaluationOutcome> history(UUID evaluationId);
}
