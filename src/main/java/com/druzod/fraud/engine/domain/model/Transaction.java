package com.druzod.fraud.engine.domain.model;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * A categorized transaction event.
 *
 * @param occurredAt EVENT TIME. Never {@code Instant.now}. Rules window on this instant only (D5).
 * @param deviceId nullable
 */
public record Transaction(
        TransactionId id,
        String externalId,
        CustomerId customerId,
        Money amount,
        MerchantId merchantId,
        String merchantCategoryCode,
        CountryCode country,
        Channel channel,
        String deviceId,
        TransactionCategory category,
        Instant occurredAt
) {
    /** Far-future guard: reject timestamps more than 24h ahead of the event-time sanity bound is
     *  impossible without a clock, so we only reject obviously absurd values (year > 9999 handled by Instant).
     *  Structural validation only; freshness is an ingestion concern. */
    public Transaction {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(externalId, "externalId");
        Objects.requireNonNull(customerId, "customerId");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(merchantId, "merchantId");
        Objects.requireNonNull(merchantCategoryCode, "merchantCategoryCode");
        Objects.requireNonNull(country, "country");
        Objects.requireNonNull(channel, "channel");
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(occurredAt, "occurredAt");
        if (externalId.isBlank()) {
            throw new IllegalArgumentException("externalId must be non-blank");
        }
        if (!merchantCategoryCode.matches("\\d{4}")) {
            throw new IllegalArgumentException("merchantCategoryCode must be 4 digits (ISO 18245 MCC)");
        }
        // Reject far-future event times relative to a generous bound derived without a clock
        // is not possible purely; keep guard on absurd distance from epoch-range sanity.
        if (occurredAt.isAfter(Instant.parse("9999-12-31T23:59:59Z"))) {
            throw new IllegalArgumentException("occurredAt in the far future");
        }
    }

    /** Convenience: a copy with a different id (used by tests/replay fixtures). */
    public Transaction withId(TransactionId newId) {
        return new Transaction(newId, externalId, customerId, amount, merchantId,
                merchantCategoryCode, country, channel, deviceId, category, occurredAt);
    }

    public boolean occurredAtIsAfter(Instant other) {
        return occurredAt.isAfter(other);
    }

    public Duration ageAt(Instant reference) {
        return Duration.between(occurredAt, reference);
    }
}
