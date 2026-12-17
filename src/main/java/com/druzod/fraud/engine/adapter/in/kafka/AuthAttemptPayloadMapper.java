package com.druzod.fraud.engine.adapter.in.kafka;

import com.druzod.fraud.engine.domain.model.AuthAttempt;
import com.druzod.fraud.engine.domain.model.AuthEventType;
import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.EventId;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.UUID;

/**
 * Converts a deserialised {@link AuthAttemptEventPayload} to a domain {@link AuthAttempt}.
 * Every schema/parse/validation failure is {@link InvalidPayloadException} (non-retryable → DLT).
 */
public final class AuthAttemptPayloadMapper {

    public static final int SUPPORTED_SCHEMA_VERSION = 1;

    public AuthAttempt toAttempt(AuthAttemptEventPayload payload) {
        if (payload == null) {
            throw new InvalidPayloadException("payload is null");
        }
        if (payload.schemaVersion() == null) {
            throw new InvalidPayloadException("schemaVersion is missing");
        }
        if (payload.schemaVersion() != SUPPORTED_SCHEMA_VERSION) {
            throw new InvalidPayloadException("unsupported schemaVersion: " + payload.schemaVersion());
        }
        try {
            return new AuthAttempt(
                    new EventId(parseUuid(payload.eventId(), "eventId")),
                    new CustomerId(requireNonBlank(payload.customerId(), "customerId")),
                    parseType(payload.type()),
                    payload.deviceId(),
                    parseInstant(payload.occurredAt()));
        } catch (InvalidPayloadException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new InvalidPayloadException("invalid auth attempt payload: " + e.getMessage(), e);
        }
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new InvalidPayloadException(field + " is missing");
        }
        return value;
    }

    private static UUID parseUuid(String value, String field) {
        requireNonBlank(value, field);
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException e) {
            throw new InvalidPayloadException(field + " is not a valid UUID: " + value, e);
        }
    }

    private static AuthEventType parseType(String value) {
        requireNonBlank(value, "type");
        try {
            return AuthEventType.valueOf(value.trim());
        } catch (IllegalArgumentException e) {
            throw new InvalidPayloadException("type is not a known AuthEventType: " + value, e);
        }
    }

    private static Instant parseInstant(String value) {
        requireNonBlank(value, "occurredAt");
        try {
            return Instant.parse(value.trim());
        } catch (DateTimeParseException e) {
            throw new InvalidPayloadException("occurredAt is not a valid ISO-8601 instant: " + value, e);
        }
    }
}
