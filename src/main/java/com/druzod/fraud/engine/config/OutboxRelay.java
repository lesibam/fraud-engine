package com.druzod.fraud.engine.config;

import com.druzod.fraud.engine.application.engine.EvaluationMetricsPort;
import com.druzod.fraud.engine.domain.model.EvaluationId;
import com.druzod.fraud.engine.domain.port.EvaluationRepositoryPort;
import com.druzod.fraud.engine.domain.port.FlagPublisherPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Transactional-outbox relay (ADR 0004 amended): polls {@code flag_outbox} for unpublished
 * rows (written in the same DB transaction as the evaluation), publishes each flag event via
 * {@link FlagPublisherPort}, then marks it published. A crash between publish and mark causes
 * a re-publish next poll — at-least-once delivery; consumers must tolerate duplicates
 * (evaluationId is the natural dedupe key). Polls every second; a single instance would
 * suffice, horizontal instances may double-publish rarely (same at-least-once note).
 */
@Component
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final int BATCH = 100;

    private final JdbcTemplate jdbc;
    private final EvaluationRepositoryPort evaluations;
    private final FlagPublisherPort flagPublisher;
    private final EvaluationMetricsPort metrics;

    public OutboxRelay(JdbcTemplate jdbc, EvaluationRepositoryPort evaluations, FlagPublisherPort flagPublisher) {
        this(jdbc, evaluations, flagPublisher, EvaluationMetricsPort.noop());
    }

    @org.springframework.beans.factory.annotation.Autowired
    public OutboxRelay(JdbcTemplate jdbc, EvaluationRepositoryPort evaluations, FlagPublisherPort flagPublisher,
                       EvaluationMetricsPort metrics) {
        this.jdbc = jdbc;
        this.evaluations = evaluations;
        this.flagPublisher = flagPublisher;
        this.metrics = metrics == null ? EvaluationMetricsPort.noop() : metrics;
    }

    @Scheduled(fixedDelay = 1000)
    void relay() {
        List<java.util.Map<String, Object>> pending;
        try {
            pending = jdbc.queryForList("""
                    SELECT evaluation_id, correlation_id, traceparent FROM flag_outbox
                    WHERE published_at IS NULL ORDER BY created_at LIMIT ?
                    """, BATCH);
        } catch (RuntimeException e) {
            log.warn("outbox poll failed: {}", e.toString());
            return;
        }
        updateBacklogGauges();
        for (var row : pending) {
            var evaluationId = (UUID) row.get("evaluation_id");
            // Restore ingress correlation (captured at insert) for log lines + outbound headers.
            var previousMdc = org.slf4j.MDC.getCopyOfContextMap();
            var previous = com.druzod.fraud.engine.application.engine.CorrelationContext.install(
                    (String) row.get("correlation_id"), (String) row.get("traceparent"));
            org.slf4j.MDC.put(com.druzod.fraud.engine.application.engine.CorrelationContext.CORRELATION_ID,
                    com.druzod.fraud.engine.application.engine.CorrelationContext.correlationId());
            try {
                var evaluation = evaluations.findById(new EvaluationId(evaluationId));
                if (evaluation.isPresent()) {
                    flagPublisher.publish(evaluation.get());
                } else {
                    log.warn("outbox row {} has no evaluation; marking published to unblock relay", evaluationId);
                }
                jdbc.update("UPDATE flag_outbox SET published_at = now() WHERE evaluation_id = ?", evaluationId);
                metrics.outboxPublished();
            } catch (RuntimeException e) {
                metrics.outboxPublishFailure();
                log.warn("outbox publish failed for evaluation {} (will retry): {}", evaluationId, e.toString());
            } finally {
                com.druzod.fraud.engine.application.engine.CorrelationContext.restore(previous);
                if (previousMdc == null) org.slf4j.MDC.clear(); else org.slf4j.MDC.setContextMap(previousMdc);
            }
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
