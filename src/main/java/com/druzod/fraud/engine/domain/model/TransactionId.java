package com.druzod.fraud.engine.domain.model;

import java.util.Objects;
import java.util.UUID;

/** UUIDv7 preferred so ids sort by creation time and index well. */
public record TransactionId(UUID value) {
    public TransactionId {
        Objects.requireNonNull(value, "value");
    }

    public static TransactionId of(String s) {
        return new TransactionId(UUID.fromString(s));
    }
}
