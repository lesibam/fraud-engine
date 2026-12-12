package com.druzod.fraud.engine.application.usecase;

import com.druzod.fraud.engine.application.dto.RecordOutcomeCommand;
import com.druzod.fraud.engine.domain.model.EvaluationId;
import com.druzod.fraud.engine.domain.model.EvaluationOutcome;
import com.druzod.fraud.engine.domain.port.EvaluationRepositoryPort;
import com.druzod.fraud.engine.domain.port.OutcomeRepositoryPort;

import java.time.Clock;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Outcome capture (Stage 1). Corrections append a new version (audit trail preserved).
 * Re-recording the identical current disposition (same outcome + source) is an idempotent
 * no-op returning the existing row — accidental double-submits don't create fake corrections.
 */
public final class RecordOutcomeUseCaseImpl implements RecordOutcomeUseCase {

    private final OutcomeRepositoryPort outcomes;
    private final EvaluationRepositoryPort evaluations;
    private final Clock clock;

    public RecordOutcomeUseCaseImpl(OutcomeRepositoryPort outcomes,
                                    EvaluationRepositoryPort evaluations,
                                    Clock clock) {
        this.outcomes = Objects.requireNonNull(outcomes, "outcomes");
        this.evaluations = Objects.requireNonNull(evaluations, "evaluations");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public EvaluationOutcome record(RecordOutcomeCommand command) {
        var evaluation = evaluations.findById(new EvaluationId(command.evaluationId()))
                .orElseThrow(() -> new NoSuchElementException("Evaluation not found: " + command.evaluationId()));

        var existing = outcomes.latestByEvaluationId(command.evaluationId());
        if (existing.isPresent()
                && existing.get().outcome() == command.outcome()
                && existing.get().source().equals(command.source())) {
            return existing.get();
        }
        var draft = new EvaluationOutcome(
                UUID.randomUUID(), // replaced by the adapter-assigned id/version on append
                command.evaluationId(),
                evaluation.transactionId(),
                command.outcome(),
                command.reason(),
                command.actor(),
                clock.instant(),
                command.source(),
                1);
        return outcomes.append(draft);
    }

    @Override
    public Optional<EvaluationOutcome> latest(UUID evaluationId) {
        return outcomes.latestByEvaluationId(evaluationId);
    }

    @Override
    public List<EvaluationOutcome> history(UUID evaluationId) {
        return outcomes.historyByEvaluationId(evaluationId);
    }
}
