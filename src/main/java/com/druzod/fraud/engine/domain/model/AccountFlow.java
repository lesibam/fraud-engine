package com.druzod.fraud.engine.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * One account flow event (Phase D). {@code merchantId} is set for REFUND/CHARGEBACK
 * flows (nullable otherwise); {@code balanceAfter} is the account balance in the flow
 * currency after the flow where the upstream system reports it (nullable).
 */
public record AccountFlow(EventId eventId, CustomerId customerId, FlowType flowType,
                          Money amount, MerchantId merchantId, BigDecimal balanceAfter,
                          Instant occurredAt) {
    public AccountFlow {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(customerId, "customerId");
        Objects.requireNonNull(flowType, "flowType");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(occurredAt, "occurredAt");
    }
}
