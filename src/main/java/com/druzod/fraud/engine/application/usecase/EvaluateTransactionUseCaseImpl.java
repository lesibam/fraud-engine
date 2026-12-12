package com.druzod.fraud.engine.application.usecase;

import com.druzod.fraud.engine.application.dto.EvaluateTransactionCommand;
import com.druzod.fraud.engine.application.dto.EvaluationResult;
import com.druzod.fraud.engine.application.engine.RuleEngine;
import com.druzod.fraud.engine.domain.port.EvaluationRepositoryPort;
import com.druzod.fraud.engine.domain.port.ProcessedEventPort;
import com.druzod.fraud.engine.domain.port.TransactionRepositoryPort;

import java.util.Objects;

/**
 * claim → saveIfAbsent → evaluate → save. The transactional boundary (one DB transaction for
 * steps 1/2/4, including the flag_outbox row) is applied by the config-layer decorator,
 * keeping this class framework-free. The outbox row is relayed to Kafka after commit by
 * OutboxRelay (ADR 0004 amended).
 */
public final class EvaluateTransactionUseCaseImpl implements EvaluateTransactionUseCase {

    private final ProcessedEventPort processedEvents;
    private final TransactionRepositoryPort transactions;
    private final EvaluationRepositoryPort evaluations;
    private final RuleEngine engine;

    public EvaluateTransactionUseCaseImpl(ProcessedEventPort processedEvents,
                                          TransactionRepositoryPort transactions,
                                          EvaluationRepositoryPort evaluations,
                                          RuleEngine engine) {
        this.processedEvents = Objects.requireNonNull(processedEvents, "processedEvents");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.evaluations = Objects.requireNonNull(evaluations, "evaluations");
        this.engine = Objects.requireNonNull(engine, "engine");
    }

    @Override
    public EvaluationResult handle(EvaluateTransactionCommand cmd) {
        if (cmd.isKafkaEvent()) {
            boolean claimed = processedEvents.claim(
                    cmd.eventId().orElseThrow(), cmd.topic(), cmd.partition(), cmd.offset());
            if (!claimed) {
                return EvaluationResult.alreadyProcessed();
            }
        }
        transactions.saveIfAbsent(cmd.transaction());
        var evaluation = engine.evaluate(cmd.transaction());
        evaluations.save(evaluation);
        return EvaluationResult.evaluated(evaluation);
    }
}
