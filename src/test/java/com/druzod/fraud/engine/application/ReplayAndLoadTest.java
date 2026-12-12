package com.druzod.fraud.engine.application;

import com.druzod.fraud.engine.application.dto.ReplayResult;
import com.druzod.fraud.engine.application.engine.*;
import com.druzod.fraud.engine.application.usecase.ReplayEvaluationsUseCaseImpl;
import com.druzod.fraud.engine.domain.model.*;
import com.druzod.fraud.engine.domain.port.*;
import com.druzod.fraud.engine.domain.rule.*;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** Replay semantics (same-ruleset no-op / new-ruleset inserts) and a throughput smoke test. */
class ReplayAndLoadTest {

    private static final Instant T = Instant.parse("2026-12-11T12:00:00Z");

    private static Channel ch() { return Channel.CARD_PRESENT; }

    static final class FakeTxRepo implements TransactionRepositoryPort {
        final List<Transaction> all = new ArrayList<>();
        @Override public boolean saveIfAbsent(Transaction t) { return all.add(t); }
        @Override public Optional<Transaction> findById(TransactionId id) {
            return all.stream().filter(t -> t.id().equals(id)).findFirst();
        }
        @Override public List<Transaction> findForCustomerBetween(CustomerId c, Instant f, Instant to) {
            return all.stream().filter(t -> t.customerId().equals(c)
                    && !t.occurredAt().isBefore(f) && t.occurredAt().isBefore(to)).toList();
        }
        @Override public List<TransactionId> findIdsOccurredBetween(Instant from, Instant to, int limit, TransactionId afterId) {
            return all.stream()
                    .filter(t -> !t.occurredAt().isBefore(from) && t.occurredAt().isBefore(to))
                    .sorted(Comparator.comparing(t -> t.id().value().toString()))
                    .filter(t -> afterId == null || t.id().value().toString().compareTo(afterId.value().toString()) > 0)
                    .limit(limit).map(Transaction::id).toList();
        }
    }

    static final class FakeEvalRepo implements EvaluationRepositoryPort {
        final List<Evaluation> saved = new ArrayList<>();
        @Override public void save(Evaluation e) {
            boolean dup = saved.stream().anyMatch(x -> x.transactionId().equals(e.transactionId())
                    && x.rulesetVersion().equals(e.rulesetVersion()));
            if (!dup) saved.add(e);
        }
        @Override public Optional<Evaluation> findByTransactionId(TransactionId id) {
            return saved.stream().filter(e -> e.transactionId().equals(id))
                    .max(Comparator.comparing(Evaluation::evaluatedAt));
        }
        @Override public FlagPage search(FlagQuery q) { throw new UnsupportedOperationException(); }
        @Override public Optional<FlagView> findFlagById(java.util.UUID flagId) { return Optional.empty(); }
        @Override public Optional<Evaluation> findById(EvaluationId evaluationId) {
            return saved.stream().filter(e -> e.id().equals(evaluationId)).findFirst();
        }
        @Override public CustomerRiskSummary summarise(CustomerId c, Duration w) { throw new UnsupportedOperationException(); }
        @Override public Map<RuleId, RuleHitStats> hitStats(Duration w) { throw new UnsupportedOperationException(); }
    }

    private RuleEngine engine(String ruleset) {
        return transaction -> new Evaluation(new EvaluationId(UUID.randomUUID()), transaction.id(),
                transaction.customerId(), new RulesetVersion(ruleset), Decision.ALLOW, 0,
                List.of(), List.of(), T, 0);
    }

    @Test
    void replaySameRulesetNoOpNewRulesetInserts() {
        var txRepo = new FakeTxRepo();
        for (int i = 0; i < 3; i++) {
            txRepo.all.add(new Transaction(new TransactionId(UUID.randomUUID()), "R-" + i, new CustomerId("C1"),
                    new Money(new BigDecimal("10"), "ZAR"), new MerchantId("M1"), "5812", new CountryCode("ZA"),
                    ch(), null, TransactionCategory.OTHER, T.plusSeconds(i)));
        }
        var evalRepo = new FakeEvalRepo();
        var replayV1 = new ReplayEvaluationsUseCaseImpl(txRepo, evalRepo, engine("v1ruleset000001"));
        ReplayResult dry = replayV1.handle(T.minusSeconds(10), T.plus(Duration.ofMinutes(1)), true, "test");
        assertEquals(3, dry.matched());
        assertEquals(0, dry.evaluated());
        assertEquals(0, dry.inserted());

        ReplayResult first = replayV1.handle(T.minusSeconds(10), T.plus(Duration.ofMinutes(1)), false, "test");
        assertEquals(3, first.inserted());
        ReplayResult again = replayV1.handle(T.minusSeconds(10), T.plus(Duration.ofMinutes(1)), false, "test");
        assertEquals(0, again.inserted()); // same ruleset -> no-op

        var replayV2 = new ReplayEvaluationsUseCaseImpl(txRepo, evalRepo, engine("v2ruleset000002"));
        ReplayResult second = replayV2.handle(T.minusSeconds(10), T.plus(Duration.ofMinutes(1)), false, "test");
        assertEquals(3, second.inserted()); // new ruleset -> second evaluation rows
        assertEquals(6, evalRepo.saved.size());
    }

    @Test
    void engineLoadSmokeAtLeast500PerSecond() {
        // Real engine path with a history-demanding rule but empty-history loader: pure in-memory work.
        FraudRule rule = new com.druzod.fraud.engine.domain.rules.VelocityCountRule();
        var def = new RuleDefinition(new RuleId("velocity-count"), 1, true, RuleMode.ACTIVE,
                Map.of("window", "PT10M", "maxCount", 5), T, "test");
        RuleRegistry registry = new RuleRegistry() {
            @Override public Snapshot snapshot() {
                return new Snapshot(Map.of(rule.id(), rule), List.of(def), RulesetVersion.from(List.of(def)));
            }
            @Override public void reload() { }
        };
        HistoryLoader loader = (c, at, s, subject, curr) -> SnapshotCustomerHistory.empty(at, curr);
        var engine = new RuleEngineImpl(registry, loader, new DefaultScoreAggregator(),
                new DefaultDecisionPolicy(30, 70, ErrorPolicy.FAIL_OPEN),
                EvaluationMetricsPort.noop(), Clock.fixed(T, ZoneOffset.UTC), () -> com.github.f4b6a3.uuid.UuidCreator.getTimeOrderedEpoch(),
                new FeatureExtractorImpl(), (f, v) -> java.util.Optional.empty(), null,
                new DefaultDecisionAggregator(30, 70));
        int n = 3000;
        long start = System.nanoTime();
        for (int i = 0; i < n; i++) {
            engine.evaluate(new Transaction(new TransactionId(UUID.randomUUID()), "LOAD-" + i, new CustomerId("C1"),
                    new Money(new BigDecimal("10"), "ZAR"), new MerchantId("M1"), "5812", new CountryCode("ZA"),
                    ch(), null, TransactionCategory.OTHER, T));
        }
        long elapsedMillis = (System.nanoTime() - start) / 1_000_000;
        double perSecond = n * 1000.0 / Math.max(1, elapsedMillis);
        System.out.println("engine load smoke: " + n + " evaluations in " + elapsedMillis + "ms = " + perSecond + "/s");
        assertTrue(perSecond >= 500, "expected >=500 eval/s, got " + perSecond);
    }
}
