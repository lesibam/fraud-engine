package com.druzod.fraud.engine.application;

import com.druzod.fraud.engine.application.engine.*;
import com.druzod.fraud.engine.domain.model.*;
import com.druzod.fraud.engine.domain.rule.*;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class RuleEngineTest {

    private static final Instant T0 = Instant.parse("2026-12-11T12:00:00Z");

    private Transaction txn(String ext) {
        return new Transaction(new TransactionId(UUID.randomUUID()), ext,
                new CustomerId("CUST-1"), new Money(new BigDecimal("100.0000"), "ZAR"),
                new MerchantId("MER-1"), "5812", new CountryCode("ZA"),
                Channel.CARD_NOT_PRESENT, null, TransactionCategory.OTHER, T0);
    }

    private FraudRule firingRule(String id, int score, Severity sev) {
        return rule(id, ctx -> new RuleOutcome.Fired(new RuleId(id), 1, sev, score, "fired " + id, Map.of("k", 1)));
    }

    private FraudRule rule(String id, java.util.function.Function<RuleContext, RuleOutcome> fn) {
        return new FraudRule() {
            @Override public RuleId id() { return new RuleId(id); }
            @Override public int version() { return 1; }
            @Override public Set<Signal> requiredSignals() { return Set.of(); }
            @Override public RuleOutcome evaluate(RuleContext ctx) { return fn.apply(ctx); }
        };
    }

    private RuleEngineImpl engine(List<FraudRule> rules, List<RuleDefinition> defs, ErrorPolicy policy) {
        RuleRegistry registry = new RuleRegistry() {
            @Override public Snapshot snapshot() {
                var byId = new java.util.HashMap<RuleId, FraudRule>();
                rules.forEach(r -> byId.put(r.id(), r));
                return new Snapshot(byId, defs, RulesetVersion.from(defs));
            }
            @Override public void reload() { }
        };
        HistoryLoader loader = (c, at, s, subject, curr) -> SnapshotCustomerHistory.empty(at, curr);
        return new RuleEngineImpl(registry, loader, new DefaultScoreAggregator(),
                new DefaultDecisionPolicy(30, 70, policy), EvaluationMetricsPort.noop(),
                Clock.fixed(T0, ZoneOffset.UTC), () -> com.github.f4b6a3.uuid.UuidCreator.getTimeOrderedEpoch(),
                new FeatureExtractorImpl(), (f, v) -> java.util.Optional.empty(), null,
                new DefaultDecisionAggregator(30, 70));
    }

    private RuleEngineImpl engineWithMandatory(List<FraudRule> rules, List<RuleDefinition> defs,
                                               Set<RuleId> mandatory) {
        RuleRegistry registry = new RuleRegistry() {
            @Override public Snapshot snapshot() {
                var byId = new java.util.HashMap<RuleId, FraudRule>();
                rules.forEach(r -> byId.put(r.id(), r));
                return new Snapshot(byId, defs, RulesetVersion.from(defs));
            }
            @Override public void reload() { }
        };
        HistoryLoader loader = (c, at, s, subject, curr) -> SnapshotCustomerHistory.empty(at, curr);
        return new RuleEngineImpl(registry, loader, new DefaultScoreAggregator(),
                new DefaultDecisionPolicy(30, 70, ErrorPolicy.FAIL_OPEN, mandatory), EvaluationMetricsPort.noop(),
                Clock.fixed(T0, ZoneOffset.UTC), () -> com.github.f4b6a3.uuid.UuidCreator.getTimeOrderedEpoch(),
                new FeatureExtractorImpl(), (f, v) -> java.util.Optional.empty(), null,
                new DefaultDecisionAggregator(30, 70));
    }

    // AUD-02 (behaviour change, justified): an ACTIVE mandatory-control firing
    // (blocklist, 60 pts) hard-blocks even though the aggregate alone would be REVIEW.
    @Test
    void mandatoryBlockRuleFiringForcesBlockRegardlessOfScore() {
        var blocklist = firingRule("blocklist", 60, Severity.CRITICAL);
        var engine = engineWithMandatory(List.of(blocklist),
                List.of(def("blocklist", RuleMode.ACTIVE)), Set.of(new RuleId("blocklist")));
        var eval = engine.evaluate(txn("TX-MAND-1"));
        assertEquals(60, eval.totalScore());
        assertEquals(Decision.BLOCK, eval.decision());
        assertEquals(1, eval.flags().size());
        assertEquals("blocklist", eval.flags().get(0).ruleId().value());
    }

    @Test
    void mandatoryBlockRuleInShadowDoesNotBlock() {
        var blocklist = firingRule("blocklist", 60, Severity.CRITICAL);
        var engine = engineWithMandatory(List.of(blocklist),
                List.of(def("blocklist", RuleMode.SHADOW)), Set.of(new RuleId("blocklist")));
        var eval = engine.evaluate(txn("TX-MAND-2"));
        assertEquals(0, eval.totalScore()); // SHADOW excluded from score
        assertEquals(Decision.ALLOW, eval.decision());
    }

    private RuleDefinition def(String id, RuleMode mode) {
        return new RuleDefinition(new RuleId(id), 1, true, mode, Map.of(), T0, "test");
    }

    @Test
    void throwingRuleIsIsolatedAndOthersStillEvaluate() {
        var bad = rule("bad-rule", ctx -> { throw new IllegalStateException("boom"); });
        var good = firingRule("good-rule", 35, Severity.HIGH);
        var engine = engine(List.of(bad, good),
                List.of(def("bad-rule", RuleMode.ACTIVE), def("good-rule", RuleMode.ACTIVE)),
                ErrorPolicy.FAIL_OPEN);
        var eval = engine.evaluate(txn("TX-1"));
        assertEquals(1, eval.flags().size());
        assertEquals(1, eval.errors().size());
        assertEquals("bad-rule", eval.errors().get(0).ruleId().value());
        assertEquals(35, eval.totalScore());
        assertEquals(Decision.REVIEW, eval.decision()); // 35 >=30 fail-open unchanged
        assertEquals(7, eval.id().value().version()); // UUIDv7 (time-ordered) evaluation ids
    }

    @Test
    void failClosedEscalatesAllowToReviewOnError() {
        var bad = rule("bad-rule", ctx -> { throw new RuleEvaluationException("missing param x"); });
        var engine = engine(List.of(bad), List.of(def("bad-rule", RuleMode.ACTIVE)), ErrorPolicy.FAIL_CLOSED);
        var eval = engine.evaluate(txn("TX-2"));
        assertEquals(0, eval.totalScore());
        assertEquals(Decision.REVIEW, eval.decision());
        assertEquals(1, eval.errors().size());
    }

    @Test
    void shadowRulesPersistedButExcludedFromScore() {
        var shadow = firingRule("shadow-rule", 60, Severity.CRITICAL);
        var active = firingRule("active-rule", 10, Severity.LOW);
        var engine = engine(List.of(shadow, active),
                List.of(def("shadow-rule", RuleMode.SHADOW), def("active-rule", RuleMode.ACTIVE)),
                ErrorPolicy.FAIL_OPEN);
        var eval = engine.evaluate(txn("TX-3"));
        assertEquals(2, eval.flags().size());
        assertEquals(10, eval.totalScore());
        assertEquals(Decision.ALLOW, eval.decision());
        assertTrue(eval.flags().stream().anyMatch(f -> f.shadow() && f.ruleId().value().equals("shadow-rule")));
        assertTrue(eval.flags().stream().anyMatch(f -> !f.shadow()));
    }

    @Test
    void scoreCappedAt100() {
        var a = firingRule("a-rule", 80, Severity.CRITICAL);
        var b = firingRule("b-rule", 80, Severity.CRITICAL);
        var engine = engine(List.of(a, b),
                List.of(def("a-rule", RuleMode.ACTIVE), def("b-rule", RuleMode.ACTIVE)),
                ErrorPolicy.FAIL_OPEN);
        var eval = engine.evaluate(txn("TX-4"));
        assertEquals(100, eval.totalScore());
        assertEquals(Decision.BLOCK, eval.decision());
    }

    @Test
    void disabledRuleNotEvaluated() {
        var r = firingRule("off-rule", 50, Severity.HIGH);
        var disabled = new RuleDefinition(new RuleId("off-rule"), 1, false, RuleMode.ACTIVE, Map.of(), T0, "test");
        var engine = engine(List.of(r), List.of(disabled), ErrorPolicy.FAIL_OPEN);
        var eval = engine.evaluate(txn("TX-5"));
        assertTrue(eval.flags().isEmpty());
        assertEquals(0, eval.totalScore());
    }

    @Test
    void registryReloadIsAtomicFromReaderPerspective() {
        // Real impl: concurrent readers always observe a coherent snapshot (same version objects).
        var port = new com.druzod.fraud.engine.domain.port.RuleDefinitionPort() {
            @Override public List<RuleDefinition> loadAll() { return List.of(def("a-rule", RuleMode.ACTIVE)); }
            @Override public RuleDefinition update(RuleId id, boolean e, RuleMode m, Map<String, Object> p, String a) {
                throw new UnsupportedOperationException();
            }
        };
        var registry = new RuleRegistryImpl(port, List.of(firingRule("a-rule", 1, Severity.LOW)), EvaluationMetricsPort.noop());
        registry.reload();
        var snap = registry.snapshot();
        assertEquals(1, snap.rulesById().size());
        assertTrue(snap.rulesById().containsKey(new RuleId("a-rule")));
        assertEquals(RulesetVersion.from(snap.definitions()), snap.rulesetVersion());
        // Second reload swaps reference, first snapshot unchanged.
        registry.reload();
        assertNotSame(snap, registry.snapshot());
        assertEquals(1, snap.rulesById().size());
    }

    @Test
    void mapRuleParametersThrowsOnMissingAndMistyped() {
        var params = new MapRuleParameters(Map.of("n", 5, "s", "PT10M", "bad", "xyz"));
        assertEquals(5, params.integer("n"));
        assertEquals(Duration.ofMinutes(10), params.duration("s"));
        assertThrows(RuleEvaluationException.class, () -> params.integer("missing"));
        assertThrows(RuleEvaluationException.class, () -> params.integer("bad"));
        assertEquals("fallback", params.orElse("missing", "fallback"));
    }
}
