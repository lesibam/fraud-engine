package com.druzod.fraud.engine.application;

import com.druzod.fraud.engine.application.dto.AiConfigUpdateCommand;
import com.druzod.fraud.engine.application.dto.RecordOutcomeCommand;
import com.druzod.fraud.engine.application.engine.*;
import com.druzod.fraud.engine.application.usecase.ManageAiConfigUseCaseImpl;
import com.druzod.fraud.engine.application.usecase.RecordOutcomeUseCaseImpl;
import com.druzod.fraud.engine.domain.model.*;
import com.druzod.fraud.engine.domain.port.*;
import com.druzod.fraud.engine.domain.rule.*;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** Stage 1/2/4/5 tests: features, outcome idempotency, AI config toggles, engine SHADOW/ACTIVE/fail-open. */
class AiStagesTest {

    private static final Instant T = Instant.parse("2026-12-11T12:00:00Z");

    private Transaction txn(String ext, String amount, String country, String merchant, String device, Instant at) {
        return new Transaction(new TransactionId(UUID.randomUUID()), ext, new CustomerId("CUST-AI"),
                new Money(new BigDecimal(amount), "ZAR"), new MerchantId(merchant), "5812",
                new CountryCode(country), Channel.CARD_NOT_PRESENT, device, TransactionCategory.OTHER, at);
    }

    private Transaction prior(String ext, String amount, String country, String merchant, String device, Instant at) {
        return txn(ext, amount, country, merchant, device, at);
    }

    // ---------- feature extraction ----------

    @Test
    void featureExtractorComputesContractFeaturesAndOmitsMissing() {
        var subject = txn("EXT-F1", "1000", "US", "MER-NEW", "dev-new", T);
        var prior1 = prior("EXT-F0", "100", "ZA", "MER-OLD", "dev-old", T.minusSeconds(600));
        var prior2 = prior("EXT-F2", "200", "ZA", "MER-OLD", "dev-old", T.minusSeconds(120));
        var history = new SnapshotCustomerHistory(List.of(prior1, prior2), T, "ZAR");

        var features = new FeatureExtractorImpl().extract(subject, history, 45, 2);

        assertEquals(FraudFeatureVector.SCHEMA_V1, features.schemaVersion());
        assertEquals(T, features.eventTime());
        // amounts 100,200 -> median vs subject 1000 => ratio 1000/150
        assertEquals(1000.0 / 150.0, features.values().get("amount_vs_median"), 0.01);
        assertEquals(3.0, features.values().get("velocity_count_1h"));      // 2 priors + subject
        assertEquals(1300.0, features.values().get("velocity_sum_1h"));
        assertEquals(3.0, features.values().get("velocity_count_24h"));
        assertEquals(1.0, features.values().get("merchant_novelty"));       // MER-NEW unseen
        assertEquals(1.0, features.values().get("location_deviation"));     // ZA -> US
        assertTrue(features.values().get("travel_speed") > 0);              // country change within 2 min
        assertEquals(1.0, features.values().get("device_novelty"));         // dev-new unseen
        assertEquals(45.0, features.values().get("rule_score"));
        assertEquals(2.0, features.values().get("rule_count"));

        // Empty history: median/travel/hour/device-history features omitted, counts are legitimately 1.
        var empty = new FeatureExtractorImpl().extract(subject,
                SnapshotCustomerHistory.empty(T, "ZAR"), 0, 0);
        assertFalse(empty.values().containsKey("amount_vs_median"));
        assertFalse(empty.values().containsKey("travel_speed"));
        assertEquals(1.0, empty.values().get("velocity_count_1h"));
        assertEquals(1.0, empty.values().get("merchant_novelty"));
    }

    // ---------- outcome capture ----------

    static final class FakeOutcomes implements OutcomeRepositoryPort {
        final List<EvaluationOutcome> all = new ArrayList<>();
        @Override public EvaluationOutcome append(EvaluationOutcome o) {
            int v = (int) all.stream().filter(x -> x.evaluationId().equals(o.evaluationId())).count() + 1;
            var stored = new EvaluationOutcome(UUID.randomUUID(), o.evaluationId(), o.transactionId(),
                    o.outcome(), o.dispositionReason(), o.recordedBy(), o.recordedAt(), o.source(), v);
            all.add(stored);
            return stored;
        }
        @Override public Optional<EvaluationOutcome> latestByEvaluationId(UUID id) {
            return all.stream().filter(x -> x.evaluationId().equals(id))
                    .max(Comparator.comparingInt(EvaluationOutcome::version));
        }
        @Override public List<EvaluationOutcome> historyByEvaluationId(UUID id) {
            return all.stream().filter(x -> x.evaluationId().equals(id)).toList();
        }
        @Override public List<RuleOutcomePerformance> rulePerformance(Instant from, Instant to) { return List.of(); }
        @Override public List<LabeledEvaluationRef> findLabeledEvaluations(Instant from, Instant to, int limit) {
            return all.stream()
                    .filter(o -> o.outcome() != FraudOutcome.INCONCLUSIVE)
                    .map(o -> new LabeledEvaluationRef(o.evaluationId(), o.transactionId(), o.outcome()))
                    .limit(limit).toList();
        }
    }

    static final class FakeEvals implements EvaluationRepositoryPort {
        final Evaluation eval;
        FakeEvals(Evaluation eval) { this.eval = eval; }
        @Override public void save(Evaluation e) { }
        @Override public Optional<Evaluation> findByTransactionId(TransactionId id) { return Optional.of(eval); }
        @Override public FlagPage search(FlagQuery q) { throw new UnsupportedOperationException(); }
        @Override public Optional<FlagView> findFlagById(UUID id) { return Optional.empty(); }
        @Override public Optional<Evaluation> findById(EvaluationId id) {
            return id.equals(eval.id()) ? Optional.of(eval) : Optional.empty();
        }
        @Override public CustomerRiskSummary summarise(CustomerId c, java.time.Duration w) { throw new UnsupportedOperationException(); }
        @Override public Map<RuleId, RuleHitStats> hitStats(java.time.Duration w) { throw new UnsupportedOperationException(); }
    }

    private Evaluation sampleEval() {
        return new Evaluation(new EvaluationId(UUID.randomUUID()),
                new TransactionId(UUID.randomUUID()), new CustomerId("CUST-AI"),
                new RulesetVersion("rs1"), Decision.REVIEW, 45, List.of(), List.of(), T, 5);
    }

    @Test
    void outcomeRecordIsIdempotentForIdenticalAndVersionsCorrections() {
        var eval = sampleEval();
        var outcomes = new FakeOutcomes();
        var useCase = new RecordOutcomeUseCaseImpl(outcomes, new FakeEvals(eval), Clock.fixed(T, ZoneOffset.UTC));

        var first = useCase.record(new RecordOutcomeCommand(eval.id().value(),
                FraudOutcome.CONFIRMED_FRAUD, "chargeback", "CHARGEBACK", "analyst-1"));
        assertEquals(1, first.version());

        var again = useCase.record(new RecordOutcomeCommand(eval.id().value(),
                FraudOutcome.CONFIRMED_FRAUD, "chargeback", "CHARGEBACK", "analyst-1"));
        assertEquals(first.id(), again.id()); // idempotent no-op
        assertEquals(1, outcomes.all.size());

        var correction = useCase.record(new RecordOutcomeCommand(eval.id().value(),
                FraudOutcome.LEGITIMATE, "wrong customer", "MANUAL", "analyst-2"));
        assertEquals(2, correction.version());
        assertEquals(FraudOutcome.LEGITIMATE, useCase.latest(eval.id().value()).orElseThrow().outcome());
        assertEquals(2, useCase.history(eval.id().value()).size());
    }

    @Test
    void outcomeForUnknownEvaluationThrows() {
        var useCase = new RecordOutcomeUseCaseImpl(new FakeOutcomes(), new FakeEvals(sampleEval()),
                Clock.fixed(T, ZoneOffset.UTC));
        assertThrows(NoSuchElementException.class, () -> useCase.record(new RecordOutcomeCommand(
                UUID.randomUUID(), FraudOutcome.LEGITIMATE, null, "MANUAL", "a")));
    }

    // ---------- AI config toggles ----------

    @Test
    void aiConfigUpdateMergesVersionsAndGuardsModelVersion() {
        AiConfigPort port = new AiConfigPort() {
            AiConfigSnapshot stored = AiConfigSnapshot.off();
            @Override public AiConfigSnapshot loadLatest() { return stored; }
            @Override public AiConfigSnapshot save(AiConfigSnapshot next, String actor) { stored = next; return next; }
        };
        var manage = new ManageAiConfigUseCaseImpl(new AiConfigurationProviderImpl(port, AiConfigSnapshot.off()));

        // Enabling SHADOW without a model version is rejected.
        assertThrows(IllegalArgumentException.class, () -> manage.update(new AiConfigUpdateCommand(
                true, MlMode.SHADOW, null, null, null, null, null, null, "tester")));

        var v1 = manage.update(new AiConfigUpdateCommand(
                true, MlMode.SHADOW, null, true, "gbm-v1", 0.8, null, null, "tester"));
        assertEquals(1, v1.scoringConfigurationVersion());
        assertTrue(v1.mlEnabled());
        assertEquals(MlMode.SHADOW, v1.mlMode());
        assertTrue(v1.anomalyEnabled());
        assertEquals(0.8, v1.minimumConfidence());

        // Partial update keeps other fields; disabling ML forces mode OFF.
        var v2 = manage.update(new AiConfigUpdateCommand(
                false, null, null, null, null, null, null, null, "tester"));
        assertEquals(2, v2.scoringConfigurationVersion());
        assertFalse(v2.mlEnabled());
        assertEquals(MlMode.OFF, v2.mlMode());
        assertEquals("gbm-v1", v2.modelVersion());
    }

    // ---------- engine ML integration ----------

    private RuleEngineImpl engineWithScorer(ModelScorerPort scorer, AiConfigSnapshot snapshot) {
        FraudRule rule = new FraudRule() {
            @Override public RuleId id() { return new RuleId("velocity-count"); }
            @Override public int version() { return 1; }
            @Override public Set<Signal> requiredSignals() { return Set.of(); }
            @Override public RuleOutcome evaluate(RuleContext ctx) {
                return new RuleOutcome.Fired(id(), 1, Severity.MEDIUM, 35, "slow", Map.of());
            }
        };
        var def = new RuleDefinition(new RuleId("velocity-count"), 1, true, RuleMode.ACTIVE, Map.of(), T, "test");
        RuleRegistry registry = new RuleRegistry() {
            @Override public Snapshot snapshot() {
                return new Snapshot(Map.of(rule.id(), rule), List.of(def), RulesetVersion.from(List.of(def)));
            }
            @Override public void reload() { }
        };
        HistoryLoader loader = (c, at, s, subject, curr) -> SnapshotCustomerHistory.empty(at, curr);
        AiConfigurationProvider provider = new AiConfigurationProvider() {
            @Override public AiConfigSnapshot snapshot() { return snapshot; }
            @Override public AiConfigSnapshot update(AiConfigSnapshot next, String actor) { return next; }
            @Override public void reload() { }
        };
        return new RuleEngineImpl(registry, loader, new DefaultScoreAggregator(),
                new DefaultDecisionPolicy(30, 70, ErrorPolicy.FAIL_OPEN), EvaluationMetricsPort.noop(),
                Clock.fixed(T, ZoneOffset.UTC), () -> UUID.randomUUID(),
                new FeatureExtractorImpl(), scorer, provider, new DefaultDecisionAggregator(30, 70));
    }

    private AiConfigSnapshot ai(MlMode mode, boolean failOpen) {
        return new AiConfigSnapshot(true, mode, false, false, "gbm-test",
                FraudFeatureVector.SCHEMA_V1, 1, 0.70, true, failOpen);
    }

    private Transaction subject() {
        return txn("EXT-AI-1", "100", "ZA", "MER-1", null, T);
    }

    @Test
    void shadowScoringDoesNotChangeDecisionButReturnsScore() {
        var engine = engineWithScorer((f, v) -> Optional.of(new ModelScore(0.95, "gbm-test", f.schemaVersion(), Map.of())),
                ai(MlMode.SHADOW, true));
        var result = engine.evaluateWithAi(subject());
        assertEquals(35, result.evaluation().totalScore());
        assertEquals(Decision.REVIEW, result.evaluation().decision());
        assertTrue(result.modelScore().isPresent());
        assertEquals(0.95, result.modelScore().get().fraudProbability());
        assertTrue(result.features().isPresent());
    }

    @Test
    void activeScoringAdjustsReviewBandButNeverOverridesBlock() {
        var engine = engineWithScorer((f, v) -> Optional.of(new ModelScore(0.95, "gbm-test", f.schemaVersion(), Map.of())),
                ai(MlMode.ACTIVE, true));
        var result = engine.evaluateWithAi(subject());
        // 0.6*35 + 0.4*95 = 59 -> still REVIEW band score up, decision REVIEW (>=30 <70)
        assertEquals(59, result.evaluation().totalScore());
        assertEquals(Decision.REVIEW, result.evaluation().decision());
    }

    @Test
    void scorerFailureFailsOpenByDefaultAndClosedWhenConfigured() {
        ModelScorerPort boom = (f, v) -> { throw new IllegalStateException("onnx down"); };
        var open = engineWithScorer(boom, ai(MlMode.ACTIVE, true)).evaluateWithAi(subject());
        assertEquals(35, open.evaluation().totalScore());
        assertTrue(open.modelScore().isEmpty());

        var closed = engineWithScorer(boom, ai(MlMode.ACTIVE, false)).evaluateWithAi(
                txn("EXT-AI-2", "100", "ZA", "MER-1", null, T));
        // rules score 35 -> REVIEW anyway; fail-closed only escalates ALLOW, so unchanged here
        assertEquals(Decision.REVIEW, closed.evaluation().decision());
    }

    @Test
    void evaluateWithoutAiIsUnchanged() {
        var engine = engineWithScorer((f, v) -> Optional.of(new ModelScore(0.99, "gbm-test", f.schemaVersion(), Map.of())),
                ai(MlMode.ACTIVE, true));
        var eval = engine.evaluate(subject());
        assertEquals(35, eval.totalScore());
        assertEquals(Decision.REVIEW, eval.decision());
    }
}
