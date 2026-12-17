package com.druzod.fraud.engine.adapter.out.persistence.adapter;

import com.druzod.fraud.engine.domain.model.AuthAttempt;
import com.druzod.fraud.engine.domain.model.AuthEventType;
import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.EventId;
import com.druzod.fraud.engine.domain.port.AuthAttemptPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** {@link AuthAttemptPort} backed by Postgres (Phase B1). Idempotent on event_id. */
@Repository
public class AuthAttemptPersistenceAdapter implements AuthAttemptPort {

    private final JdbcTemplate jdbc;

    public AuthAttemptPersistenceAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public boolean record(AuthAttempt attempt) {
        int inserted = jdbc.update("""
                        INSERT INTO auth_attempt (event_id, customer_id, type, device_id, occurred_at)
                        VALUES (?, ?, ?, ?, ?)
                        ON CONFLICT (event_id) DO NOTHING
                        """,
                attempt.eventId().value(), attempt.customerId().value(), attempt.type().name(),
                attempt.deviceId(), Timestamp.from(attempt.occurredAt()));
        return inserted == 1;
    }

    @Override
    @Transactional(readOnly = true)
    public List<AuthAttempt> findByCustomerBetween(CustomerId customerId, Instant fromInclusive,
                                                   Instant toInclusive, int limit) {
        if (limit < 1) {
            return List.of();
        }
        var newestFirst = jdbc.query("""
                        SELECT event_id, type, device_id, occurred_at FROM auth_attempt
                        WHERE customer_id = ? AND occurred_at >= ? AND occurred_at <= ?
                        ORDER BY occurred_at DESC
                        LIMIT ?
                        """,
                (rs, rowNum) -> new AuthAttempt(
                        new EventId(rs.getObject("event_id", UUID.class)),
                        customerId,
                        AuthEventType.valueOf(rs.getString("type")),
                        rs.getString("device_id"),
                        rs.getTimestamp("occurred_at").toInstant()),
                customerId.value(), Timestamp.from(fromInclusive), Timestamp.from(toInclusive), limit);
        var ascending = new ArrayList<>(newestFirst);
        java.util.Collections.reverse(ascending);
        return ascending;
    }
}
