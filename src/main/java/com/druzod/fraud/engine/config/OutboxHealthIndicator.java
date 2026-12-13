package com.druzod.fraud.engine.config;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Outbox-aware health detail (observability plan §4B): UP when the outbox table is
 * queryable, with pending-count / oldest-age detail for dashboards. Age breaches are
 * alerted via the {@code fraud.outbox.oldest.age} gauge rather than failing readiness,
 * so a publish backlog degrades visibly without flapping orchestrator probes.
 */
@Component
public class OutboxHealthIndicator implements HealthIndicator {

    private final JdbcTemplate jdbc;

    public OutboxHealthIndicator(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Health health() {
        try {
            var row = jdbc.queryForMap("""
                    SELECT count(*) AS pending,
                           coalesce(max(extract(epoch from (now() - created_at))), 0) AS oldest_age_seconds
                    FROM flag_outbox WHERE published_at IS NULL
                    """);
            long pending = ((Number) row.get("pending")).longValue();
            long oldest = Math.max(0L, Math.round(((Number) row.get("oldest_age_seconds")).doubleValue()));
            return Health.up()
                    .withDetail("pending", pending)
                    .withDetail("oldestAgeSeconds", oldest)
                    .build();
        } catch (RuntimeException e) {
            return Health.down(e).build();
        }
    }
}
