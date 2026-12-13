package com.druzod.fraud.engine.adapter.in.kafka;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Wire payload mirroring dev-guide §5.3 (inbound event schema v1).
 *
 * <p>{@code amount} is intentionally a {@code String}: it is deserialised straight
 * to {@code BigDecimal} by {@link PayloadMapper}. A JSON number here would invite
 * float corruption somewhere in the chain. {@code occurredAt} likewise stays a
 * String so parsing/validation failures surface as {@link InvalidPayloadException}
 * from the mapper rather than as opaque databind errors.
 *
 * <p>All fields are nullable at this layer; presence/validity checks live in
 * {@link PayloadMapper} so every failure is classified uniformly as non-retryable.
 * {@code deviceId} is the only genuinely optional field.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TransactionEventPayload(
        String eventId,
        Integer schemaVersion,
        String transactionId,
        String externalId,
        String customerId,
        @tools.jackson.databind.annotation.JsonDeserialize(using = StrictAmountDeserializer.class) String amount,
        String currency,
        String merchantId,
        String merchantCategoryCode,
        String country,
        String channel,
        String deviceId,
        String category,
        String occurredAt
) {
}
