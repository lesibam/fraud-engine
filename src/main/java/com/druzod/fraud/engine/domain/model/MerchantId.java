package com.druzod.fraud.engine.domain.model;

import java.util.Objects;

/** Merchant identifier. Non-blank, max 64 chars. */
public record MerchantId(String value) {
    public MerchantId {
        Objects.requireNonNull(value, "value");
        if (value.isBlank() || value.length() > 64) {
            throw new IllegalArgumentException("MerchantId must be non-blank and at most 64 chars");
        }
    }
}
