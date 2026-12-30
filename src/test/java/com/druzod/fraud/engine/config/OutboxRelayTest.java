package com.druzod.fraud.engine.config;

import com.druzod.fraud.engine.application.engine.CorrelationContext;
import com.druzod.fraud.engine.application.engine.EvaluationMetricsPort;
import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.Decision;
import com.druzod.fraud.engine.domain.model.Evaluation;
import com.druzod.fraud.engine.domain.model.EvaluationId;
import com.druzod.fraud.engine.domain.model.RulesetVersion;
import com.druzod.fraud.engine.domain.model.TransactionId;
import com.druzod.fraud.engine.domain.port.EvaluationRepositoryPort;
import com.druzod.fraud.engine.domain.port.FlagPublisherPort;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * OutboxRelay parallel publishing (steady-load fix): batches publish concurrently
 * across customers on virtual threads while each customer's rows stay sequential.
 */
class OutboxRelayTest {

    /**
     * Minimal JdbcTemplate fake simulating the claim protocol: the claim query
     * (UPDATE ... claimed_at ... SKIP LOCKED) returns up to LIMIT rows that are
     * unpublished and not under a fresh claim, marking them claimed atomically.
     */
    static final class FakeJdbc extends JdbcTemplate {
        List<Map<String, Object>> rows = List.of();
        final List<UUID> updated = new CopyOnWriteArrayList<>();
        final java.util.Set<UUID> published = ConcurrentHashMap.newKeySet();
        final Map<UUID, java.time.Instant> claimedAt = new ConcurrentHashMap<>();
        volatile String lastQuerySql;

        @Override
        public synchronized List<Map<String, Object>> queryForList(String sql, Object... args) {
            lastQuerySql = sql;
            if (!sql.contains("claimed_at")) {
                return rows;
            }
            int limit = args.length > 0 && args[0] instanceof Number n ? n.intValue() : 200;
            var now = java.time.Instant.now();
            var claimed = new ArrayList<Map<String, Object>>();
            for (var row : rows) {
                if (claimed.size() >= limit) {
                    break;
                }
                var id = (UUID) row.get("evaluation_id");
                if (published.contains(id)) {
                    continue;
                }
                var existing = claimedAt.get(id);
                if (existing != null && existing.isAfter(now.minusSeconds(120))) {
                    continue; // under a fresh lease — SKIP LOCKED equivalent
                }
                claimedAt.put(id, now);
                claimed.add(row);
            }
            return claimed;
        }

        @Override
        public Map<String, Object> queryForMap(String sql, Object... args) {
            return Map.of("pending", 0L, "oldest_age_seconds", 0.0);
        }

        @Override
        public int update(String sql, Object... args) {
            var id = (UUID) args[0];
            updated.add(id);
            published.add(id);
            return 1;
        }
    }

    private static Evaluation evaluation(UUID id, String customerId) {
        return new Evaluation(new EvaluationId(id), TransactionId.of(id.toString()),
                new CustomerId(customerId), new RulesetVersion("v1"), Decision.BLOCK, 80,
                List.of(), List.of(), Instant.parse("2026-12-13T00:00:00Z"), 1L);
    }

    private static Map<String, Object> row(UUID id, String correlationId) {
        var row = new java.util.HashMap<String, Object>();
        row.put("evaluation_id", id);
        row.put("correlation_id", correlationId);
        row.put("traceparent", null);
        return row;
    }

    // AUD-08: lease-expiry reclaim — a row claimed >2min ago (crashed relay) is
    // reclaimed and published; a freshly-claimed row (live peer) is left alone.
    @Test
    void expiredLeaseIsReclaimedFreshClaimIsSkipped() {
        var jdbc = new FakeJdbc();
        var staleId = UUID.randomUUID();
        var freshId = UUID.randomUUID();
        jdbc.rows = List.of(row(staleId, "corr-stale"), row(freshId, "corr-fresh"));
        jdbc.claimedAt.put(staleId, java.time.Instant.now().minusSeconds(121)); // expired lease
        jdbc.claimedAt.put(freshId, java.time.Instant.now()); // live peer claim

        var evaluations = mock(EvaluationRepositoryPort.class);
        when(evaluations.findById(any())).thenAnswer(inv -> {
            var requested = (EvaluationId) inv.getArgument(0);
            return Optional.of(evaluation(requested.value(), "CUST-LEASE"));
        });
        var publisher = mock(FlagPublisherPort.class);
        mockPublish(publisher, (evaluation, firstAttempt) -> { });

        var relay = new OutboxRelay(jdbc, evaluations, publisher, EvaluationMetricsPort.noop(), 4);
        relay.relay();

        assertTrue(jdbc.published.contains(staleId), "expired lease must be reclaimed and published");
        assertFalse(jdbc.published.contains(freshId), "fresh claim must not be stolen from the peer relay");
        assertEquals(1, jdbc.updated.size());
    }

    @Test
    void publishesInParallelAcrossCustomersButSeriallyWithinCustomer() throws Exception {
        var jdbc = new FakeJdbc();
        var byId = new ConcurrentHashMap<UUID, Evaluation>();
        var rows = new ArrayList<Map<String, Object>>();
        var expectedOrderPerCustomer = new java.util.LinkedHashMap<String, List<UUID>>();
        for (String customer : List.of("CUST-A", "CUST-B", "CUST-C")) {
            var ids = new ArrayList<UUID>();
            for (int i = 0; i < 3; i++) {
                var id = UUID.randomUUID();
                ids.add(id);
                byId.put(id, evaluation(id, customer));
                rows.add(row(id, "corr-" + customer + "-" + i));
            }
            expectedOrderPerCustomer.put(customer, ids);
        }
        jdbc.rows = rows;

        var evaluations = mock(EvaluationRepositoryPort.class);
        when(evaluations.findById(any())).thenAnswer(inv -> {
            var requested = (EvaluationId) inv.getArgument(0);
            return Optional.ofNullable(byId.get(requested.value()));
        });

        var completionOrder = new CopyOnWriteArrayList<UUID>();
        var correlationsSeen = new ConcurrentHashMap<UUID, String>();
        var publisher = mock(FlagPublisherPort.class);
        when(publisher.toString()).thenReturn("publisher");
        mockPublish(publisher, (evaluation, firstAttempt) -> {
            Thread.sleep(60); // simulate Kafka send latency
            completionOrder.add(evaluation.id().value());
            correlationsSeen.put(evaluation.id().value(), CorrelationContext.correlationId());
        });

        var relay = new OutboxRelay(jdbc, evaluations, publisher, EvaluationMetricsPort.noop(), 24);
        long start = System.nanoTime();
        relay.relay();
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        assertEquals(9, jdbc.updated.size(), "all rows marked published");
        assertTrue(elapsedMs < 420,
                "9 x 60ms serial = 540ms; parallel-across-customers should be ~180ms, was " + elapsedMs + "ms");
        for (var entry : expectedOrderPerCustomer.entrySet()) {
            var seenForCustomer = completionOrder.stream()
                    .filter(id -> entry.getValue().contains(id)).toList();
            assertEquals(entry.getValue(), seenForCustomer,
                    "per-customer publish order must be preserved for " + entry.getKey());
        }
        // Correlation captured on the outbox row was restored in the publishing thread
        for (var entry : expectedOrderPerCustomer.entrySet()) {
            for (int i = 0; i < 3; i++) {
                assertEquals("corr-" + entry.getKey() + "-" + i,
                        correlationsSeen.get(entry.getValue().get(i)));
            }
        }
    }

    @Test
    void oneFailureDoesNotBlockOthersAndRowStaysUnpublished() {
        var jdbc = new FakeJdbc();
        var good = UUID.randomUUID();
        var bad = UUID.randomUUID();
        jdbc.rows = List.of(row(good, "corr-good"), row(bad, "corr-bad"));

        var evaluations = mock(EvaluationRepositoryPort.class);
        when(evaluations.findById(any())).thenAnswer(inv -> {
            var requested = ((EvaluationId) inv.getArgument(0)).value();
            return Optional.of(evaluation(requested, "CUST-X"));
        });

        var failures = new AtomicLong();
        var metrics = new EvaluationMetricsPort() {
            @Override public void ruleOutcome(com.druzod.fraud.engine.domain.rule.RuleId r, String o,
                                              com.druzod.fraud.engine.domain.rule.RuleMode m) { }
            @Override public void evaluationDuration(Decision d, long ms) { }
            @Override public void decision(Decision d) { }
            @Override public void duplicateEvent() { }
            @Override public void rulesetVersion(String v) { }
            @Override public void outboxPublishFailure() { failures.incrementAndGet(); }
            @Override public void incrementExceptions(String category, String statusBand) { }
        };
        var publisher = mock(FlagPublisherPort.class);
        mockPublish(publisher, (evaluation, firstAttempt) -> {
            if (evaluation.id().value().equals(bad)) {
                throw new RuntimeException("broker down");
            }
        });

        new OutboxRelay(jdbc, evaluations, publisher, metrics, 4).relay();

        assertEquals(List.of(good), jdbc.updated, "only the successful row is marked published");
        assertEquals(1, failures.get());
    }

    @Test
    void twoConcurrentRelaysClaimDisjointRowsWithoutDuplicates() throws Exception {
        var jdbc = new FakeJdbc();
        var byId = new ConcurrentHashMap<UUID, Evaluation>();
        var rows = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < 20; i++) {
            var id = UUID.randomUUID();
            byId.put(id, evaluation(id, "CUST-" + (i % 5)));
            rows.add(row(id, "corr-" + i));
        }
        jdbc.rows = rows;

        var evaluations = mock(EvaluationRepositoryPort.class);
        when(evaluations.findById(any())).thenAnswer(inv -> {
            var requested = (EvaluationId) inv.getArgument(0);
            return Optional.ofNullable(byId.get(requested.value()));
        });

        var publishedIds = new CopyOnWriteArrayList<UUID>();
        var publisher = mock(FlagPublisherPort.class);
        mockPublish(publisher, (evaluation, firstAttempt) -> {
            Thread.sleep(40); // widen the race window: without claiming both relays would take all rows
            publishedIds.add(evaluation.id().value());
        });

        var relay1 = new OutboxRelay(jdbc, evaluations, publisher, EvaluationMetricsPort.noop(), 24);
        var relay2 = new OutboxRelay(jdbc, evaluations, publisher, EvaluationMetricsPort.noop(), 24);
        var t1 = new Thread(relay1::relay);
        var t2 = new Thread(relay2::relay);
        t1.start(); t2.start();
        t1.join(30_000); t2.join(30_000);

        assertTrue(jdbc.lastQuerySql.contains("SKIP LOCKED") && jdbc.lastQuerySql.contains("claimed_at"),
                "relay must claim rows atomically, sql was: " + jdbc.lastQuerySql);
        assertEquals(20, publishedIds.size(), "every row published exactly once across both relays");
        assertEquals(20, publishedIds.stream().distinct().count(), "no duplicate publishes");
        assertEquals(20, jdbc.updated.stream().distinct().count());
    }

    @FunctionalInterface
    private interface PublishAction {
        void run(Evaluation evaluation, boolean first) throws Exception;
    }

    private static void mockPublish(FlagPublisherPort publisher, PublishAction action) {
        org.mockito.Mockito.doAnswer(inv -> {
            action.run(inv.getArgument(0), true);
            return null;
        }).when(publisher).publish(any(Evaluation.class));
    }
}
