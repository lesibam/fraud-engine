package com.druzod.fraud.engine.domain.model;

import java.time.Instant;
import java.util.Objects;

/** One use of a device by a customer (Phase B2 device-network signal). */
public record DeviceCustomerRef(CustomerId customerId, Instant occurredAt) {
    public DeviceCustomerRef {
        Objects.requireNonNull(customerId, "customerId");
        Objects.requireNonNull(occurredAt, "occurredAt");
    }
}
