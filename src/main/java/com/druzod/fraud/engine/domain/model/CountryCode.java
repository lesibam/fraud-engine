package com.druzod.fraud.engine.domain.model;

import java.util.Locale;
import java.util.Objects;

/** ISO 3166 alpha-2 country code. Exactly 2 chars, uppercased in constructor. */
public record CountryCode(String value) implements Comparable<CountryCode> {
    public CountryCode {
        Objects.requireNonNull(value, "value");
        value = value.toUpperCase(Locale.ROOT);
        if (value.length() != 2) {
            throw new IllegalArgumentException("CountryCode must be exactly 2 chars");
        }
    }

    @Override
    public int compareTo(CountryCode other) {
        return this.value.compareTo(other.value);
    }
}
