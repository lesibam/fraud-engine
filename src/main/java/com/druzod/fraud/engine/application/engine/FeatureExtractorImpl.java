package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.model.FraudFeatureVector;
import com.druzod.fraud.engine.domain.model.Money;
import com.druzod.fraud.engine.domain.model.Transaction;
import com.druzod.fraud.engine.domain.rule.CustomerHistory;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Feature definitions (schema {@code fraud-features-v1}). Missing-value strategy:
 * a feature is <b>omitted</b> when it cannot be computed (no prior history, currency
 * mismatch, null device) — adapters/models must treat absent as missing, never as 0,
 * except counts/sums over a loaded-but-empty history, which are legitimately 0.
 *
 * <ul>
 *   <li>amount_vs_median / amount_deviation: txn amount ÷ (and minus 1 vs) 30d median, same currency only.</li>
 *   <li>velocity_count_*: prior count in window + 1 (the subject transaction).</li>
 *   <li>velocity_sum_*: prior sum in window + subject amount; omitted on currency mismatch in history.</li>
 *   <li>merchant_novelty: 1 if customer never transacted with this merchant before, else 0.</li>
 *   <li>location_deviation: 1 if previous transaction's country differs, else 0.</li>
 *   <li>travel_speed: 1 / hours since previous transaction when the country changed (proxy — no geo coordinates exist), else 0.</li>
 *   <li>hour_deviation: 1 if the transaction hour (UTC) is outside the customer's habitual hours.</li>
 *   <li>device_novelty: 1 if no prior (30d) transaction used this deviceId; omitted when deviceId is null.</li>
 *   <li>rule_score / rule_count: deterministic engine outputs for this evaluation.</li>
 * </ul>
 */
public final class FeatureExtractorImpl implements FeatureExtractor {

    private static final Duration MEDIAN_WINDOW = Duration.ofDays(30);
    private static final Duration ONE_HOUR = Duration.ofHours(1);
    private static final Duration DAY = Duration.ofHours(24);

    @Override
    public FraudFeatureVector extract(Transaction transaction, CustomerHistory history, int ruleScore, int ruleCount) {
        Objects.requireNonNull(transaction, "transaction");
        Objects.requireNonNull(history, "history");
        Map<String, Double> values = new LinkedHashMap<>();
        String currency = transaction.amount().currency();

        history.medianAmount(MEDIAN_WINDOW)
                .filter(median -> median.currency().equals(currency))
                .ifPresent(median -> {
                    double ratio = transaction.amount().amount()
                            .divide(median.amount(), 10, java.math.RoundingMode.HALF_UP)
                            .doubleValue();
                    values.put("amount_vs_median", ratio);
                    values.put("amount_deviation", ratio - 1.0);
                });

        values.put("velocity_count_1h", (double) (history.countWithin(ONE_HOUR) + 1));
        values.put("velocity_count_24h", (double) (history.countWithin(DAY) + 1));
        sumWithin(history, ONE_HOUR, currency).ifPresent(sum ->
                values.put("velocity_sum_1h", sum.add(transaction.amount().amount()).doubleValue()));
        sumWithin(history, DAY, currency).ifPresent(sum ->
                values.put("velocity_sum_24h", sum.add(transaction.amount().amount()).doubleValue()));

        values.put("merchant_novelty", history.hasTransactedWith(transaction.merchantId()) ? 0.0 : 1.0);

        history.previousTransaction().ifPresent(prev -> {
            boolean countryChanged = !prev.country().equals(transaction.country());
            values.put("location_deviation", countryChanged ? 1.0 : 0.0);
            double hours = Duration.between(prev.occurredAt(), transaction.occurredAt()).toMinutes() / 60.0;
            values.put("travel_speed", countryChanged && hours > 0 ? 1.0 / hours : 0.0);
        });

        if (!history.habitualHours().isEmpty()) {
            int hour = transaction.occurredAt().atOffset(ZoneOffset.UTC).getHour();
            values.put("hour_deviation", history.habitualHours().contains(hour) ? 0.0 : 1.0);
        }

        if (transaction.deviceId() != null) {
            boolean deviceSeen = history.within(MEDIAN_WINDOW).stream()
                    .anyMatch(t -> transaction.deviceId().equals(t.deviceId()));
            values.put("device_novelty", deviceSeen ? 0.0 : 1.0);
        }

        values.put("rule_score", (double) ruleScore);
        values.put("rule_count", (double) ruleCount);
        return new FraudFeatureVector(FraudFeatureVector.SCHEMA_V1, transaction.occurredAt(), values);
    }

    private static java.util.Optional<BigDecimal> sumWithin(CustomerHistory history, Duration window, String currency) {
        try {
            Money sum = history.sumWithin(window);
            return sum.currency().equals(currency) ? java.util.Optional.of(sum.amount()) : java.util.Optional.empty();
        } catch (IllegalArgumentException currencyMismatch) {
            return java.util.Optional.empty();
        }
    }
}
