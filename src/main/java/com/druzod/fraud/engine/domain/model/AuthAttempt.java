package com.druzod.fraud.engine.domain.model;

import java.time.Instant;
import java.util.Objects;

/**
 * One recorded auth/attempt event for a customer (Phase B1). {@code deviceId} is the
 * only optional field (nullable). Event-id is the idempotency key.
 */
public record AuthAttempt(EventId eventId, CustomerId customerId, AuthEventType type,
                          String deviceId, Instant occurredAt) {
    public AuthAttempt {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(customerId, "customerId");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(occurredAt, "occurredAt");
    }
}
