package com.druzod.fraud.engine.domain.model;

import java.util.Objects;

/** Customer identifier. Non-blank, max 64 chars. */
public record CustomerId(String value) {
    public CustomerId {
        Objects.requireNonNull(value, "value");
        if (value.isBlank() || value.length() > 64) {
            throw new IllegalArgumentException("CustomerId must be non-blank and at most 64 chars");
        }
    }
}
