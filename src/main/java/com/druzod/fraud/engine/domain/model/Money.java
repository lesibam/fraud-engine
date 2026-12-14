package com.druzod.fraud.engine.domain.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Objects;

/**
 * Money. {@code BigDecimal} only — a double here is a defect.
 * Scale is normalised to 4 in the constructor; currency is a 3-letter ISO-4217 code.
 */
public record Money(BigDecimal amount, String currency) {

    /** AUD-11: real ISO-4217 codes only (cached once; includes XXX). Length-only
     *  validation previously accepted phantom codes like ZZZ. */
    private static final java.util.Set<String> ISO_CURRENCIES = java.util.Currency.getAvailableCurrencies().stream()
            .map(java.util.Currency::getCurrencyCode)
            .collect(java.util.stream.Collectors.toUnmodifiableSet());

    public Money {
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(currency, "currency");
        currency = currency.toUpperCase(Locale.ROOT);
        if (currency.length() != 3) {
            throw new IllegalArgumentException("currency must be a 3-letter ISO-4217 code");
        }
        if (!ISO_CURRENCIES.contains(currency)) {
            throw new IllegalArgumentException("currency is not a valid ISO-4217 code: " + currency);
        }
        if (amount.signum() < 0) {
            throw new IllegalArgumentException("amount must not be negative");
        }
        try {
            amount = amount.setScale(4, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException e) {
            // QA-D1: scale >4dp must surface as a validation failure (REST 400 /
            // Kafka InvalidPayload), not an opaque 500. Money is the choke point
            // protecting both entry paths.
            throw new IllegalArgumentException(
                    "amount must have at most 4 decimal places: " + amount.toPlainString(), e);
        }
    }

    public boolean isGreaterThan(Money other) {
        requireSameCurrency(other);
        return amount.compareTo(other.amount) > 0;
    }

    public boolean isGreaterThanOrEqualTo(Money other) {
        requireSameCurrency(other);
        return amount.compareTo(other.amount) >= 0;
    }

    public Money plus(Money other) {
        requireSameCurrency(other);
        return new Money(amount.add(other.amount), currency);
    }

    private void requireSameCurrency(Money other) {
        Objects.requireNonNull(other, "other");
        if (!currency.equals(other.currency)) {
            throw new IllegalArgumentException("currency mismatch: " + currency + " vs " + other.currency);
        }
    }
}
