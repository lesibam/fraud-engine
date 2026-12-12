package com.druzod.fraud.engine.domain.model;

import com.druzod.fraud.engine.domain.rule.RuleId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class DomainModelValidationTest {

    private static final Instant T = Instant.parse("2026-12-11T12:00:00Z");

    private Transaction txn() {
        return new Transaction(new TransactionId(UUID.randomUUID()), "EXT-1", new CustomerId("C1"),
                new Money(new BigDecimal("10"), "ZAR"), new MerchantId("M1"), "5812",
                new CountryCode("ZA"), Channel.ATM, null, TransactionCategory.CASH_WITHDRAWAL, T);
    }

    @Test
    void idValidationBranches() {
        assertThrows(IllegalArgumentException.class, () -> new CustomerId("  "));
        assertThrows(IllegalArgumentException.class, () -> new CustomerId("x".repeat(65)));
        assertThrows(IllegalArgumentException.class, () -> new MerchantId(""));
        assertThrows(IllegalArgumentException.class, () -> new MerchantId("y".repeat(65)));
        assertThrows(NullPointerException.class, () -> new EventId(null));
        assertThrows(NullPointerException.class, () -> new EvaluationId(null));
        assertThrows(NullPointerException.class, () -> new TransactionId(null));
        assertEquals("0193f2a1-7c4e-7a3b-9f21-1d4c8e6b2a91", EventId.of("0193f2a1-7c4e-7a3b-9f21-1d4c8e6b2a91").value().toString());
        assertEquals("0193f2a1-7c4e-7a3b-9f21-1d4c8e6b2a91", EvaluationId.of("0193f2a1-7c4e-7a3b-9f21-1d4c8e6b2a91").value().toString());
    }

    @Test
    void transactionValidationAndHelpers() {
        var tx = txn();
        assertThrows(NullPointerException.class, () -> new Transaction(null, "E", tx.customerId(), tx.amount(),
                tx.merchantId(), "5812", tx.country(), Channel.ATM, null, TransactionCategory.OTHER, T));
        assertThrows(IllegalArgumentException.class, () -> new Transaction(tx.id(), " ", tx.customerId(), tx.amount(),
                tx.merchantId(), "5812", tx.country(), Channel.ATM, null, TransactionCategory.OTHER, T));
        assertThrows(NullPointerException.class, () -> new Transaction(tx.id(), "E", tx.customerId(), tx.amount(),
                tx.merchantId(), "5812", tx.country(), Channel.ATM, null, TransactionCategory.OTHER, null));

        var otherId = new TransactionId(UUID.randomUUID());
        assertEquals(otherId, tx.withId(otherId).id());
        assertTrue(tx.occurredAtIsAfter(T.minusSeconds(1)));
        assertFalse(tx.occurredAtIsAfter(T));
        assertEquals(Duration.ofHours(1), tx.ageAt(T.plus(Duration.ofHours(1))));
        assertThrows(NullPointerException.class, () -> new RulesetVersion(null));
        assertThrows(IllegalArgumentException.class, () -> new RulesetVersion(" "));
        assertThrows(NullPointerException.class, () -> RulesetVersion.from(null));
    }

    @Test
    void moneyBranches() {
        var m = new Money(new BigDecimal("10"), "ZAR");
        assertTrue(m.isGreaterThanOrEqualTo(new Money(new BigDecimal("10"), "ZAR")));
        assertTrue(m.isGreaterThanOrEqualTo(new Money(new BigDecimal("9"), "ZAR")));
        assertFalse(m.isGreaterThanOrEqualTo(new Money(new BigDecimal("11"), "ZAR")));
        assertThrows(NullPointerException.class, () -> new Money(null, "ZAR"));
        assertThrows(NullPointerException.class, () -> new Money(new BigDecimal("1"), null));
    }

    @Test
    void aiStageModelValidation() {
        // EvaluationOutcome guards
        var now = T;
        assertThrows(IllegalArgumentException.class, () -> new EvaluationOutcome(
                UUID.randomUUID(), UUID.randomUUID(), new TransactionId(UUID.randomUUID()),
                FraudOutcome.LEGITIMATE, null, "x".repeat(151), now, "MANUAL", 1));
        assertThrows(IllegalArgumentException.class, () -> new EvaluationOutcome(
                UUID.randomUUID(), UUID.randomUUID(), new TransactionId(UUID.randomUUID()),
                FraudOutcome.LEGITIMATE, null, "analyst", now, "  ", 1));
        assertThrows(IllegalArgumentException.class, () -> new EvaluationOutcome(
                UUID.randomUUID(), UUID.randomUUID(), new TransactionId(UUID.randomUUID()),
                FraudOutcome.LEGITIMATE, null, "analyst", now, "MANUAL", 0));
        var outcome = new EvaluationOutcome(UUID.randomUUID(), UUID.randomUUID(),
                new TransactionId(UUID.randomUUID()), FraudOutcome.CONFIRMED_FRAUD, "cb", "a", now, "CHARGEBACK", 2);
        assertEquals(2, outcome.version());

        // AiConfigSnapshot defaults + guards + version copy
        var off = AiConfigSnapshot.off();
        assertFalse(off.mlEnabled());
        assertEquals(MlMode.OFF, off.mlMode());
        assertEquals("none", off.modelVersion());
        assertEquals(FraudFeatureVector.SCHEMA_V1, off.featureSchemaVersion());
        assertEquals(7, off.withScoringConfigurationVersion(7).scoringConfigurationVersion());
        assertThrows(IllegalArgumentException.class, () -> new AiConfigSnapshot(
                false, MlMode.OFF, false, false, "none", "v1", 0, 1.5, true, true));

        // ModelScore bounds + null contributions normalize to empty
        assertThrows(IllegalArgumentException.class,
                () -> new ModelScore(1.5, "gbm-v1", "fraud-features-v1", Map.of()));
        assertTrue(new ModelScore(0.5, "gbm-v1", "fraud-features-v1", null).contributions().isEmpty());

        // FraudFeatureVector copies the map and rejects nulls
        var vector = new FraudFeatureVector(FraudFeatureVector.SCHEMA_V1, now, Map.of("rule_score", 10.0));
        assertThrows(UnsupportedOperationException.class, () -> vector.values().put("x", 1.0));
        assertThrows(NullPointerException.class, () -> new FraudFeatureVector(null, now, Map.of()));

        // Analyst summary types normalize null lists / keep provenance
        var summary = new FraudCaseSummary("s", null, List.of("e1"), null, null);
        assertTrue(summary.suspiciousIndicators().isEmpty());
        assertEquals("", summary.recommendedAnalystAction());
        var persisted = new PersistedAnalystSummary(UUID.randomUUID(), UUID.randomUUID(),
                "OPENAI", "gpt-4o-mini", summary, now);
        assertEquals("gpt-4o-mini", persisted.model());
        assertThrows(NullPointerException.class, () -> new PersistedAnalystSummary(
                UUID.randomUUID(), UUID.randomUUID(), "OPENAI", "m", null, now));

        // Anomaly result + rule performance plain carriers
        assertTrue(new AnomalyResult(1.2, "iso-v1", null).contributions().isEmpty());
        var perf = new RuleOutcomePerformance(new com.druzod.fraud.engine.domain.rule.RuleId("velocity-count"),
                10, 3, 2, 1, 0.6);
        assertEquals(0.6, perf.precision());
    }

    @Test
    void evaluationAndFlagValidation() {
        assertThrows(IllegalArgumentException.class, () -> new FraudFlag(
                new RuleId("a-rule"), 1, Severity.LOW, 101, "r", Map.of(), false));
        assertThrows(IllegalArgumentException.class, () -> new Evaluation(
                new EvaluationId(UUID.randomUUID()), new TransactionId(UUID.randomUUID()),
                new CustomerId("C1"), new RulesetVersion("v1"), Decision.ALLOW, -1,
                List.of(), List.of(), T, 0));
        var eval = new Evaluation(new EvaluationId(UUID.randomUUID()), new TransactionId(UUID.randomUUID()),
                new CustomerId("C1"), new RulesetVersion("v1"), Decision.ALLOW, 0,
                List.of(), List.of(), T, 0);
        assertFalse(eval.isFlagged());
        assertThrows(UnsupportedOperationException.class, () -> eval.flags().add(
                new FraudFlag(new RuleId("a-rule"), 1, Severity.LOW, 1, "r", Map.of(), false)));
    }
}
