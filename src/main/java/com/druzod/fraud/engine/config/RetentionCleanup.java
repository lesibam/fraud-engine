package com.druzod.fraud.engine.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Nightly retention (ADR 0003): prunes {@code processed_event} rows older than 7 days —
 * the idempotency ledger only needs to cover the Kafka retention window. Runs daily
 * (first run 60s after startup). Partitioning of the large tables is documented, not implemented.
 */
@Component
public class RetentionCleanup {

    private static final Logger log = LoggerFactory.getLogger(RetentionCleanup.class);

    private final JdbcTemplate jdbc;

    public RetentionCleanup(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Scheduled(initialDelay = 60_000, fixedDelay = 86_400_000)
    void pruneProcessedEvents() {
        try {
            int deleted = jdbc.update("DELETE FROM processed_event WHERE processed_at < now() - interval '7 days'");
            if (deleted > 0) {
                log.info("retention cleanup deleted {} processed_event rows older than 7 days", deleted);
            }
        } catch (RuntimeException e) {
            log.warn("retention cleanup failed: {}", e.toString());
        }
    }
}
