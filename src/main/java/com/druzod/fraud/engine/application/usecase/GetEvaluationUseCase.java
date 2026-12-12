package com.druzod.fraud.engine.application.usecase;

import com.druzod.fraud.engine.domain.model.Evaluation;
import com.druzod.fraud.engine.domain.model.TransactionId;

import java.util.Optional;

public interface GetEvaluationUseCase {
    Optional<Evaluation> handle(TransactionId transactionId);
}
