package com.druzod.fraud.engine.config;

import com.druzod.fraud.engine.application.engine.CorrelationContext;
import com.druzod.fraud.engine.application.engine.EvaluationMetricsPort;
import com.druzod.fraud.engine.domain.model.Evaluation;
import com.druzod.fraud.engine.domain.model.EvaluationId;
import com.druzod.fraud.engine.domain.port.EvaluationRepositoryPort;
import com.druzod.fraud.engine.domain.port.FlagPublisherPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;

/**
 * Transactional-outbox relay (ADR 0004 amended): polls {@code flag_outbox} for unpublished
 * rows (written in the same DB transaction as the evaluation), publishes each flag event via
 * {@link FlagPublisherPort}, then marks it published. A crash between publish and mark causes
 * a re-publish next poll — at-least-once delivery; consumers must tolerate duplicates
 * (evaluationId is the natural dedupe key — a crash between publish and mark still
 * re-publishes once after lease expiry). Polls every second. Rows are claimed atomically
 * (see {@link #claimBatch()}), so multiple instances relay disjoint batches; a false claim
 * is impossible, though a publisher crash mid-batch can still re-send after the lease.
 *
 * <p><b>Parallel publishing (steady-load fix, 2026-12-13):</b> a batch is published by
 * virtual threads, grouped by {@code customerId} — rows for one customer run sequentially
 * (preserving per-customer publish order on the customer-keyed topic) while different
 * customers publish concurrently, bounded by {@code fraud.outbox.publish-parallelism}.
 * The previous serial loop capped drain at ~30 flags/s (each {@code publish()} blocks on
 * the Kafka send future), which a flag-heavy burst outran — backlog hit 9k rows / 267 s
 * during the steady load test. Ingress correlation captured on the outbox row (V7) is
 * restored per row inside the publishing thread.
 */
@Component
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final int BATCH = 200;
    private static final int DEFAULT_PARALLELISM = 24;

    private final JdbcTemplate jdbc;
    private final EvaluationRepositoryPort evaluations;
    private final FlagPublisherPort flagPublisher;
    private final EvaluationMetricsPort metrics;
    private final int publishParallelism;

    public OutboxRelay(JdbcTemplate jdbc, EvaluationRepositoryPort evaluations, FlagPublisherPort flagPublisher) {
        this(jdbc, evaluations, flagPublisher, EvaluationMetricsPort.noop(), DEFAULT_PARALLELISM);
    }

    public OutboxRelay(JdbcTemplate jdbc, EvaluationRepositoryPort evaluations, FlagPublisherPort flagPublisher,
                       EvaluationMetricsPort metrics) {
        this(jdbc, evaluations, flagPublisher, metrics, DEFAULT_PARALLELISM);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public OutboxRelay(JdbcTemplate jdbc, EvaluationRepositoryPort evaluations, FlagPublisherPort flagPublisher,
                       EvaluationMetricsPort metrics,
                       @org.springframework.beans.factory.annotation.Value("${fraud.outbox.publish-parallelism:24}")
                       int publishParallelism) {
        this.jdbc = jdbc;
        this.evaluations = evaluations;
        this.flagPublisher = flagPublisher;
        this.metrics = metrics == null ? EvaluationMetricsPort.noop() : metrics;
        this.publishParallelism = Math.max(1, publishParallelism);
    }

    /** One outbox row plus its loaded evaluation, ready to publish. */
    private record PendingPublish(UUID evaluationId, Evaluation evaluation,
                                  String correlationId, String traceparent) {
    }

    /**
     * Atomically claims up to {@link #BATCH} unpublished rows for this instance. The single
     * UPDATE ... FOR UPDATE SKIP LOCKED ... RETURNING statement guarantees disjoint claims
     * across instances (no SELECT-then-publish race — that previously caused every flag to
     * be published once per instance). A crashed claimer\'s rows are reclaimable after the
     * lease ({@code claimed_at} older than 2 minutes, well above the 10 s publish timeout).
     */
    private List<Map<String, Object>> claimBatch() {
        return jdbc.queryForList("""
                UPDATE flag_outbox SET claimed_at = now()
                WHERE evaluation_id IN (
                    SELECT evaluation_id FROM flag_outbox
                    WHERE published_at IS NULL
                      AND (claimed_at IS NULL OR claimed_at < now() - interval '2 minutes')
                    ORDER BY created_at
                    LIMIT ?
                    FOR UPDATE SKIP LOCKED
                )
                RETURNING evaluation_id, correlation_id, traceparent
                """, BATCH);
    }

    @Scheduled(fixedDelay = 1000)
    void relay() {
        List<Map<String, Object>> rows;
        try {
            rows = claimBatch();
        } catch (RuntimeException e) {
            log.warn("outbox claim failed: {}", e.toString());
            return;
        }
        updateBacklogGauges();
        if (rows.isEmpty()) {
            return;
        }

        // Load phase (sequential): resolve evaluations; orphan rows are marked published.
        var byCustomer = new LinkedHashMap<String, List<PendingPublish>>();
        for (var row : rows) {
            var evaluationId = (UUID) row.get("evaluation_id");
            var found = evaluations.findById(new EvaluationId(evaluationId));
            if (found.isEmpty()) {
                log.warn("outbox row {} has no evaluation; marking published to unblock relay", evaluationId);
                jdbc.update("UPDATE flag_outbox SET published_at = now() WHERE evaluation_id = ?", evaluationId);
                metrics.outboxPublished();
                continue;
            }
            var pending = new PendingPublish(evaluationId, found.get(),
                    (String) row.get("correlation_id"), (String) row.get("traceparent"));
            byCustomer.computeIfAbsent(found.get().customerId().value(), k -> new ArrayList<>()).add(pending);
        }
        if (byCustomer.isEmpty()) {
            return;
        }

        // Publish phase: one sequential task per customer, tasks run concurrently on
        // virtual threads (publish() blocks on the Kafka future), capped by a semaphore.
        var permits = new Semaphore(publishParallelism);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var futures = new ArrayList<Future<?>>();
            for (var group : byCustomer.values()) {
                futures.add(executor.submit(() -> publishGroup(group, permits)));
            }
            for (var future : futures) {
                try {
                    future.get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    log.warn("outbox relay interrupted while publishing batch");
                    break;
                } catch (ExecutionException e) {
                    log.warn("outbox publish group failed unexpectedly: {}", e.getCause());
                }
            }
        }
    }

    private void publishGroup(List<PendingPublish> group, Semaphore permits) {
        for (var pending : group) {
            publishOne(pending, permits);
        }
    }

    private void publishOne(PendingPublish pending, Semaphore permits) {
        var acquired = false;
        var previousMdc = MDC.getCopyOfContextMap();
        var previous = CorrelationContext.install(pending.correlationId(), pending.traceparent());
        MDC.put(CorrelationContext.CORRELATION_ID, CorrelationContext.correlationId());
        try {
            permits.acquire();
            acquired = true;
            flagPublisher.publish(pending.evaluation());
            jdbc.update("UPDATE flag_outbox SET published_at = now() WHERE evaluation_id = ?",
                    pending.evaluationId());
            metrics.outboxPublished();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            metrics.outboxPublishFailure();
            log.warn("outbox publish interrupted for evaluation {} (will retry): {}", pending.evaluationId(), e.toString());
        } catch (RuntimeException e) {
            metrics.outboxPublishFailure();
            log.warn("outbox publish failed for evaluation {} (will retry): {}", pending.evaluationId(), e.toString());
        } finally {
            if (acquired) {
                permits.release();
            }
            CorrelationContext.restore(previous);
            if (previousMdc == null) MDC.clear(); else MDC.setContextMap(previousMdc);
        }
    }

    private void updateBacklogGauges() {
        try {
            var row = jdbc.queryForMap("""
                    SELECT count(*) AS pending,
                           coalesce(max(extract(epoch from (now() - created_at))), 0) AS oldest_age_seconds
                    FROM flag_outbox WHERE published_at IS NULL
                    """);
            long pending = ((Number) row.get("pending")).longValue();
            long oldest = Math.max(0L, Math.round(((Number) row.get("oldest_age_seconds")).doubleValue()));
            metrics.outboxBacklog(pending, oldest);
        } catch (RuntimeException e) {
            log.debug("outbox backlog gauge update failed: {}", e.toString());
        }
    }
}
