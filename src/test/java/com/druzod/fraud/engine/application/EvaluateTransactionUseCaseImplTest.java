package com.druzod.fraud.engine.application;

import com.druzod.fraud.engine.application.dto.EvaluateTransactionCommand;
import com.druzod.fraud.engine.application.engine.RuleEngine;
import com.druzod.fraud.engine.application.usecase.EvaluateTransactionUseCaseImpl;
import com.druzod.fraud.engine.domain.model.Channel;
import com.druzod.fraud.engine.domain.model.CountryCode;
import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.Decision;
import com.druzod.fraud.engine.domain.model.Evaluation;
import com.druzod.fraud.engine.domain.model.EvaluationId;
import com.druzod.fraud.engine.domain.model.MerchantId;
import com.druzod.fraud.engine.domain.model.Money;
import com.druzod.fraud.engine.domain.model.RulesetVersion;
import com.druzod.fraud.engine.domain.model.Transaction;
import com.druzod.fraud.engine.domain.model.TransactionCategory;
import com.druzod.fraud.engine.domain.model.TransactionId;
import com.druzod.fraud.engine.domain.port.EvaluationRepositoryPort;
import com.druzod.fraud.engine.domain.port.MlScorePort;
import com.druzod.fraud.engine.domain.port.ProcessedEventPort;
import com.druzod.fraud.engine.domain.port.TransactionRepositoryPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class EvaluateTransactionUseCaseImplTest {

    private ProcessedEventPort processedEvents;
    private TransactionRepositoryPort transactions;
    private EvaluationRepositoryPort evaluations;
    private RuleEngine engine;
    private EvaluateTransactionUseCaseImpl useCase;

    private static Transaction sampleTransaction() {
        var id = new TransactionId(UUID.randomUUID());
        return new Transaction(id, "EXT-1", new CustomerId("CUST-1"),
                new Money(new BigDecimal("10.00"), "ZAR"), new MerchantId("MER-1"), "5812",
                new CountryCode("ZA"), Channel.CARD_PRESENT, "dev-1",
                TransactionCategory.ENTERTAINMENT, Instant.parse("2026-12-13T00:00:00Z"));
    }

    private static Evaluation sampleEvaluation(Transaction txn) {
        return new Evaluation(new EvaluationId(UUID.randomUUID()), txn.id(), txn.customerId(),
                new RulesetVersion("v1"), Decision.ALLOW, 0, List.of(), List.of(),
                Instant.parse("2026-12-13T00:00:01Z"), 1L);
    }

    @BeforeEach
    void setUp() {
        processedEvents = mock(ProcessedEventPort.class);
        transactions = mock(TransactionRepositoryPort.class);
        evaluations = mock(EvaluationRepositoryPort.class);
        engine = mock(RuleEngine.class);
        useCase = new EvaluateTransactionUseCaseImpl(processedEvents, transactions, evaluations,
                engine, mock(MlScorePort.class));
    }

    @Test
    void externalIdConflictReturnsAlreadyProcessedWithoutEvaluating() {
        // Regression (poison-pill e2e 2026-12-13): resubmission with an existing
        // external_id but a fresh transaction id must no-op, not FK-crash on save.
        var txn = sampleTransaction();
        when(transactions.saveIfAbsent(txn)).thenReturn(false);

        var result = useCase.handle(EvaluateTransactionCommand.sync(txn));

        assertTrue(result.isAlreadyProcessed());
        verify(engine, never()).evaluateWithAi(any());
        verify(evaluations, never()).save(any());
    }

    @Test
    void freshTransactionIsEvaluatedAndSaved() {
        var txn = sampleTransaction();
        var evaluation = sampleEvaluation(txn);
        when(transactions.saveIfAbsent(txn)).thenReturn(true);
        when(engine.evaluateWithAi(txn)).thenReturn(new RuleEngine.EngineResult(
                evaluation, java.util.Optional.empty(), java.util.Optional.empty(),
                com.druzod.fraud.engine.domain.model.AiConfigSnapshot.off()));

        var result = useCase.handle(EvaluateTransactionCommand.sync(txn));

        assertEquals(evaluation, result.evaluation().orElseThrow());
        verify(evaluations).save(evaluation);
    }
}
