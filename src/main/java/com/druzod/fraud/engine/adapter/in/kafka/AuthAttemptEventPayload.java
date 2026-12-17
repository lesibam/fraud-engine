package com.druzod.fraud.engine.adapter.in.kafka;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Wire payload for {@code fraud.auth.attempts.v1} (Phase B1). All fields nullable at
 * this layer; presence/validity checks live in {@link AuthAttemptPayloadMapper} so
 * every failure classifies uniformly as non-retryable (DLT). {@code deviceId} is the
 * only genuinely optional field.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AuthAttemptEventPayload(
        String eventId,
        Integer schemaVersion,
        String customerId,
        String type,
        String deviceId,
        String occurredAt
) {
}
