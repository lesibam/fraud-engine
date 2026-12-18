package com.druzod.fraud.engine.domain.model;

import java.time.Instant;
import java.util.Objects;

/** One transaction by a customer at a merchant (Phase D beneficiary-network signal). */
public record MerchantSenderRef(CustomerId customerId, Instant occurredAt) {
    public MerchantSenderRef {
        Objects.requireNonNull(customerId, "customerId");
        Objects.requireNonNull(occurredAt, "occurredAt");
    }
}
