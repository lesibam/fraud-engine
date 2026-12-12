package com.druzod.fraud.engine.config;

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

    public OutboxRelay(JdbcTemplate jdbc, EvaluationRepositoryPort evaluations, FlagPublisherPort flagPublisher) {
        this.jdbc = jdbc;
        this.evaluations = evaluations;
        this.flagPublisher = flagPublisher;
    }

    @Scheduled(fixedDelay = 1000)
    void relay() {
        List<UUID> pending;
        try {
            pending = jdbc.queryForList("""
                    SELECT evaluation_id FROM flag_outbox WHERE published_at IS NULL
                    ORDER BY created_at LIMIT ?
                    """, UUID.class, BATCH);
        } catch (RuntimeException e) {
            log.warn("outbox poll failed: {}", e.toString());
            return;
        }
        for (UUID evaluationId : pending) {
            try {
                var evaluation = evaluations.findById(new EvaluationId(evaluationId));
                if (evaluation.isPresent()) {
                    flagPublisher.publish(evaluation.get());
                } else {
                    log.warn("outbox row {} has no evaluation; marking published to unblock relay", evaluationId);
                }
                jdbc.update("UPDATE flag_outbox SET published_at = now() WHERE evaluation_id = ?", evaluationId);
            } catch (RuntimeException e) {
                log.warn("outbox publish failed for evaluation {} (will retry): {}", evaluationId, e.toString());
            }
        }
    }
}
