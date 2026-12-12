package com.druzod.fraud.engine.config;

import com.druzod.fraud.engine.application.dto.EvaluateTransactionCommand;
import com.druzod.fraud.engine.application.dto.EvaluationResult;
import com.druzod.fraud.engine.application.engine.EvaluationMetricsPort;
import com.druzod.fraud.engine.application.usecase.EvaluateTransactionUseCase;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Config-layer decorator giving EvaluateTransactionUseCase its single DB transaction
 * (claim → save → evaluate → save, incl. the flag_outbox row) without Spring annotations
 * in the application layer (§3.1). Flag notification is NOT published here anymore:
 * the outbox row written in this transaction is relayed to Kafka by {@link OutboxRelay}
 * (ADR 0004 amended) — publishing after commit loses the notification on crash, the
 * outbox does not; the residual risk is at-least-once duplicates.
 */
public final class TransactionalEvaluateUseCase implements EvaluateTransactionUseCase {

    private final EvaluateTransactionUseCase delegate;
    private final TransactionTemplate transactions;
    private final EvaluationMetricsPort metrics;

    public TransactionalEvaluateUseCase(EvaluateTransactionUseCase delegate,
                                        TransactionTemplate transactions,
                                        EvaluationMetricsPort metrics) {
        this.delegate = delegate;
        this.transactions = transactions;
        this.metrics = metrics;
    }

    @Override
    public EvaluationResult handle(EvaluateTransactionCommand cmd) {
        EvaluationResult result = transactions.execute(status -> delegate.handle(cmd));
        if (result == null) {
            throw new IllegalStateException("evaluate use case returned no result");
        }
        if (result.isAlreadyProcessed()) {
            metrics.duplicateEvent();
        }
        return result;
    }
}
