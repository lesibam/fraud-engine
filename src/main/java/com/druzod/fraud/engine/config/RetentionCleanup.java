package com.druzod.fraud.engine.config;

import com.druzod.fraud.engine.config.properties.FraudEngineProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Nightly retention (ADR 0003):
 * <ul>
 *   <li>{@code processed_event} rows older than 7 days — the idempotency ledger only needs
 *       to cover the Kafka retention window.</li>
 *   <li>Published {@code flag_outbox} rows older than 7 days (unpublished rows are never
 *       pruned; the relay still needs them).</li>
 *   <li>{@code transaction} rows (with evaluations/flags/errors via FK cascade) older than
 *       {@code fraud.engine.retention.transaction-days} (default 365, 0 disables), deleted
 *       in bounded batches to avoid long locks. This is the operational answer to unbounded
 *       growth until/unless RANGE partitioning is adopted — see ADR 0003 for why naive
 *       RANGE partitioning conflicts with this schema's unique constraints.</li>
 * </ul>
 * Runs daily (first run 60s after startup).
 */
@Component
public class RetentionCleanup {

    private static final Logger log = LoggerFactory.getLogger(RetentionCleanup.class);
    private static final int TX_BATCH = 1_000;
    private static final int TX_MAX_BATCHES_PER_RUN = 100;

    private final JdbcTemplate jdbc;
    private final FraudEngineProperties properties;

    public RetentionCleanup(JdbcTemplate jdbc, FraudEngineProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    @Scheduled(initialDelay = 60_000, fixedDelay = 86_400_000)
    void pruneProcessedEvents() {
        try {
            int deleted = jdbc.update("DELETE FROM processed_event WHERE processed_at < now() - interval '7 days'");
            if (deleted > 0) {
                log.info("retention cleanup deleted {} processed_event rows older than 7 days", deleted);
            }
            int pruned = jdbc.update("""
                    DELETE FROM flag_outbox
                    WHERE published_at IS NOT NULL AND published_at < now() - interval '7 days'
                    """);
            if (pruned > 0) {
                log.info("retention cleanup deleted {} published flag_outbox rows older than 7 days", pruned);
            }
            pruneOldTransactions();
        } catch (RuntimeException e) {
            log.warn("retention cleanup failed: {}", e.toString());
        }
    }

    private void pruneOldTransactions() {
        int days = properties.retention() == null ? 0 : properties.retention().transactionDays();
        if (days <= 0) {
            return;
        }
        int total = 0;
        for (int batch = 0; batch < TX_MAX_BATCHES_PER_RUN; batch++) {
            int deleted = jdbc.update("""
                    DELETE FROM "transaction"
                    WHERE id IN (
                        SELECT id FROM "transaction"
                        WHERE occurred_at < now() - (INTERVAL '1 day' * ?)
                        LIMIT ?
                    )
                    """, days, TX_BATCH);
            total += deleted;
            if (deleted < TX_BATCH) {
                break;
            }
        }
        if (total > 0) {
            log.info("retention cleanup deleted {} transactions (with cascaded evaluations/flags) older than {} days",
                    total, days);
        }
    }
}
