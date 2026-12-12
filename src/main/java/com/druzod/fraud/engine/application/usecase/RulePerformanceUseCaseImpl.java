package com.druzod.fraud.engine.application.usecase;

import com.druzod.fraud.engine.domain.model.RuleOutcomePerformance;
import com.druzod.fraud.engine.domain.port.OutcomeRepositoryPort;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

public final class RulePerformanceUseCaseImpl implements RulePerformanceUseCase {

    private final OutcomeRepositoryPort outcomes;

    public RulePerformanceUseCaseImpl(OutcomeRepositoryPort outcomes) {
        this.outcomes = Objects.requireNonNull(outcomes, "outcomes");
    }

    @Override
    public List<RuleOutcomePerformance> handle(Instant from, Instant to) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("from must be before or equal to to");
        }
        return outcomes.rulePerformance(from, to);
    }
}
