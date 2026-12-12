package com.druzod.fraud.engine.domain.model;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable, event-time feature snapshot for one transaction (Stage 2 feature contract).
 * Computed purely from the transaction + its as-of-event-time history snapshot — replayable:
 * the same inputs always produce the same vector. Features that cannot be computed for a
 * given transaction/customer history are <b>omitted</b> from {@code values} (the documented
 * missing-value strategy for schema v1: absent = not computable, never fabricated).
 *
 * @param schemaVersion feature schema version (currently {@code fraud-features-v1})
 * @param eventTime     the subject transaction's occurredAt
 * @param values        feature name -> value, keyed by {@link #FEATURE_NAMES_V1}
 */
public record FraudFeatureVector(
        String schemaVersion,
        Instant eventTime,
        Map<String, Double> values
) {
    /** Current feature schema version. Bump when feature definitions change. */
    public static final String SCHEMA_V1 = "fraud-features-v1";

    /** Ordered feature names for schema v1 — model adapters must use exactly this order. */
    public static final List<String> FEATURE_NAMES_V1 = List.of(
            "amount_vs_median",
            "amount_deviation",
            "velocity_count_1h",
            "velocity_sum_1h",
            "velocity_count_24h",
            "velocity_sum_24h",
            "merchant_novelty",
            "location_deviation",
            "travel_speed",
            "hour_deviation",
            "device_novelty",
            "rule_score",
            "rule_count");

    public FraudFeatureVector {
        Objects.requireNonNull(schemaVersion, "schemaVersion");
        Objects.requireNonNull(eventTime, "eventTime");
        Objects.requireNonNull(values, "values");
        values = Map.copyOf(values);
    }
}
