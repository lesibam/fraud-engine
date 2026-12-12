package com.druzod.fraud.engine.domain.model;

import java.util.Objects;
import java.util.UUID;

/** Idempotency key for an inbound event. */
public record EventId(UUID value) {
    public EventId {
        Objects.requireNonNull(value, "value");
    }

    public static EventId of(String s) {
        return new EventId(UUID.fromString(s));
    }
}
