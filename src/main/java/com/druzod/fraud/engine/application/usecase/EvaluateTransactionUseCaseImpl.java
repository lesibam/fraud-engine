package com.druzod.fraud.engine.application.usecase;

import com.druzod.fraud.engine.application.dto.EvaluateTransactionCommand;
import com.druzod.fraud.engine.application.dto.EvaluationResult;
import com.druzod.fraud.engine.application.engine.RuleEngine;
import com.druzod.fraud.engine.domain.port.EvaluationRepositoryPort;
import com.druzod.fraud.engine.domain.port.MlScorePort;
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
    private final MlScorePort mlScores;

    public EvaluateTransactionUseCaseImpl(ProcessedEventPort processedEvents,
                                          TransactionRepositoryPort transactions,
                                          EvaluationRepositoryPort evaluations,
                                          RuleEngine engine,
                                          MlScorePort mlScores) {
        this.processedEvents = Objects.requireNonNull(processedEvents, "processedEvents");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.evaluations = Objects.requireNonNull(evaluations, "evaluations");
        this.engine = Objects.requireNonNull(engine, "engine");
        this.mlScores = mlScores == null ? (evaluationId, score, features, snapshot) -> { } : mlScores;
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
        // external_id is the business idempotency key (UNIQUE): a resubmission whose
        // external_id already exists is a duplicate — ack/no-op. Proceeding would insert
        // an evaluation FK-referencing a transaction id that was never stored (new UUID,
        // same external_id), crashing the transaction into a retry storm ending in the
        // DLT. (Found by the poison-pill e2e, 2026-12-13.)
        if (!transactions.saveIfAbsent(cmd.transaction())) {
            return EvaluationResult.alreadyProcessed();
        }
        var engineResult = engine.evaluateWithAi(cmd.transaction());
        var evaluation = engineResult.evaluation();
        evaluations.save(evaluation);
        // Same DB transaction (config decorator): persist score + feature snapshot when
        // ML actually scored (SHADOW or ACTIVE). No-op when ML is OFF/unavailable.
        engineResult.modelScore().ifPresent(score -> mlScores.persist(
                evaluation.id().value(), score,
                engineResult.features().orElseThrow(() -> new IllegalStateException("model score without features")),
                engineResult.aiSnapshot()));
        return EvaluationResult.evaluated(evaluation);
    }
}
