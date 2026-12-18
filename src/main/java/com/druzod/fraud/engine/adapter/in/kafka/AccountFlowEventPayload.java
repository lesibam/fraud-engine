package com.druzod.fraud.engine.adapter.in.kafka;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Wire payload for {@code fraud.account.flows.v1} (Phase D). All fields nullable at
 * this layer; checks live in {@link AccountFlowPayloadMapper}. {@code amount} and
 * {@code balanceAfter} are decimal <em>strings</em> (strict deserializer rejects JSON
 * numbers, like the transaction amount contract). {@code merchantId} is required for
 * REFUND/CHARGEBACK, optional otherwise; {@code balanceAfter} is optional.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AccountFlowEventPayload(
        String eventId,
        Integer schemaVersion,
        String customerId,
        String flowType,
        @tools.jackson.databind.annotation.JsonDeserialize(using = StrictAmountDeserializer.class) String amount,
        String currency,
        String merchantId,
        @tools.jackson.databind.annotation.JsonDeserialize(using = StrictAmountDeserializer.class) String balanceAfter,
        String occurredAt
) {
}
