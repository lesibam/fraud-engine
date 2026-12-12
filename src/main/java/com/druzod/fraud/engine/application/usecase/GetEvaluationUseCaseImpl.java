package com.druzod.fraud.engine.application.usecase;

import com.druzod.fraud.engine.domain.model.Evaluation;
import com.druzod.fraud.engine.domain.model.TransactionId;
import com.druzod.fraud.engine.domain.port.EvaluationRepositoryPort;

import java.util.Optional;

public final class GetEvaluationUseCaseImpl implements GetEvaluationUseCase {
    private final EvaluationRepositoryPort evaluations;

    public GetEvaluationUseCaseImpl(EvaluationRepositoryPort evaluations) {
        this.evaluations = evaluations;
    }

    @Override
    public Optional<Evaluation> handle(TransactionId transactionId) {
        return evaluations.findByTransactionId(transactionId);
    }
}
