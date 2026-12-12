package com.druzod.fraud.engine.application.usecase;

import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.port.CustomerRiskSummary;
import com.druzod.fraud.engine.domain.port.EvaluationRepositoryPort;

import java.time.Duration;
import java.util.Objects;

public final class CustomerRiskSummaryUseCaseImpl implements CustomerRiskSummaryUseCase {
    private final EvaluationRepositoryPort evaluations;

    public CustomerRiskSummaryUseCaseImpl(EvaluationRepositoryPort evaluations) {
        this.evaluations = evaluations;
    }

    @Override
    public CustomerRiskSummary handle(CustomerId customerId, Duration window) {
        return evaluations.summarise(customerId, window == null ? Duration.ofDays(30) : window);
    }
}
