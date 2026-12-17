package com.druzod.fraud.engine.application;

import com.druzod.fraud.engine.application.engine.DeclarativeRule;
import com.druzod.fraud.engine.application.engine.DeclarativeRuleSpec;
import com.druzod.fraud.engine.application.engine.MapRuleParameters;
import com.druzod.fraud.engine.application.engine.SnapshotCustomerHistory;
import com.druzod.fraud.engine.domain.model.Channel;
import com.druzod.fraud.engine.domain.model.CountryCode;
import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.MerchantId;
import com.druzod.fraud.engine.domain.model.Money;
import com.druzod.fraud.engine.domain.model.Transaction;
import com.druzod.fraud.engine.domain.model.TransactionCategory;
import com.druzod.fraud.engine.domain.model.TransactionId;
import com.druzod.fraud.engine.domain.rule.RuleContext;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Declarative (YAML-spec) rule evaluation: facts, combinators, param overrides,
 * insufficient-history behaviour. Specs are built from maps exactly as the YAML
 * loader produces them.
 */
class DeclarativeRuleTest {

    private static Transaction txn(String amount, String currency, String merchant,
                                   String country, String occurredAt) {
        return new Transaction(new TransactionId(UUID.randomUUID()), "EXT-" + UUID.randomUUID(),
                new CustomerId("CUST-1"), new Money(new BigDecimal(amount), currency),
                new MerchantId(merchant), "5812", new CountryCode(country),
                Channel.CARD_PRESENT, "dev-1", TransactionCategory.ENTERTAINMENT,
                Instant.parse(occurredAt));
    }

    private static RuleContext ctx(Transaction subject, List<Transaction> prior,
                                   Map<String, Object> params) {
        var history = new SnapshotCustomerHistory(prior, subject.occurredAt(), subject.amount().currency());
        return new RuleContext(subject, new MapRuleParameters(params), history);
    }

    private static DeclarativeRule rule(Map<String, Object> specMap) {
        return new DeclarativeRule(DeclarativeRuleSpec.fromMap(specMap));
    }

    private static boolean fired(RuleOutcome outcome) {
        return outcome instanceof RuleOutcome.Fired;
    }

    @Test
    void nightTimeHighValueFromYamlShape() {
        var rule = rule(Map.of(
                "id", "night-time-high-value", "severity", "HIGH", "score", 25,
                "message", "night high value", "signals", List.of(),
                "all", List.of(
                        Map.of("fact", "hourUtc", "op", "between", "values", List.of(0, 3)),
                        Map.of("fact", "amount", "op", "gte", "value", 10000, "currency", "ZAR"))));
        var night = txn("15000.00", "ZAR", "MER-1", "ZA", "2026-12-13T02:00:00Z");
        var day = txn("15000.00", "ZAR", "MER-1", "ZA", "2026-12-13T10:00:00Z");
        var wrongCurrency = txn("15000.00", "USD", "MER-1", "ZA", "2026-12-13T02:00:00Z");
        assertTrue(fired(rule.evaluate(ctx(night, List.of(), Map.of()))));
        var dayOutcome = rule.evaluate(ctx(day, List.of(), Map.of()));
        assertInstanceOf(RuleOutcome.NotFired.class, dayOutcome);
        assertInstanceOf(RuleOutcome.NotFired.class, rule.evaluate(ctx(wrongCurrency, List.of(), Map.of())),
                "currency condition must not pass for USD when ZAR required");
        // evidence carries the compared facts
        var firedOutcome = (RuleOutcome.Fired) rule.evaluate(ctx(night, List.of(), Map.of()));
        assertEquals("15000", String.valueOf(firedOutcome.evidence().get("amount")));
        assertEquals("2", String.valueOf(firedOutcome.evidence().get("hourUtc")));
    }

    @Test
    void recentCountWindowFact() {
        var rule = rule(Map.of(
                "id", "burst", "severity", "MEDIUM", "score", 10, "message", "burst",
                "signals", List.of("RECENT_TRANSACTIONS"),
                "all", List.of(Map.of("fact", "recentCount", "window", "PT10M", "op", "gt", "value", 5))));
        var subject = txn("10.00", "ZAR", "MER-1", "ZA", "2026-12-13T10:06:00Z");
        var prior6 = List.of(0, 1, 2, 3, 4, 5).stream()
                .map(i -> txn("10.00", "ZAR", "MER-1", "ZA", "2026-12-13T10:0" + i + ":00Z")).toList();
        var prior2 = prior6.subList(0, 2);
        assertTrue(fired(rule.evaluate(ctx(subject, prior6, Map.of()))));
        assertInstanceOf(RuleOutcome.NotFired.class, rule.evaluate(ctx(subject, prior2, Map.of())));
    }

    @Test
    void paramOverrideBeatsYamlLiteralAndEmptyHistoryDoesNotFire() {
        var rule = rule(Map.of(
                "id", "high-value-new-merchant", "severity", "MEDIUM", "score", 20,
                "message", "new merchant high value",
                "signals", List.of("MERCHANT_HISTORY", "LAST_LOCATION"),
                "all", List.of(
                        Map.of("fact", "hasHistory", "op", "isTrue"),
                        Map.of("fact", "merchantKnown", "op", "isFalse"),
                        Map.of("fact", "amount", "op", "gte", "param", "minAmount", "value", 5000, "currency", "ZAR"))));
        var prior = List.of(txn("100.00", "ZAR", "MER-OLD", "ZA", "2026-12-12T10:00:00Z"));
        var at6000 = txn("6000.00", "ZAR", "MER-NEW", "ZA", "2026-12-13T10:00:00Z");
        var at5500 = txn("5500.00", "ZAR", "MER-NEW", "ZA", "2026-12-13T10:00:00Z");
        // default param present (minAmount=6000 from rule_definition-style params)
        assertInstanceOf(RuleOutcome.NotFired.class,
                rule.evaluate(ctx(at5500, prior, Map.of("minAmount", 6000))),
                "5500 < param floor 6000 must not fire");
        assertTrue(fired(rule.evaluate(ctx(at6000, prior, Map.of("minAmount", 6000)))));
        // absent param falls back to YAML literal 5000
        assertTrue(fired(rule.evaluate(ctx(at5500, prior, Map.of()))));
        // empty history -> hasHistory false -> never fires (insufficient data, no throw)
        assertInstanceOf(RuleOutcome.NotFired.class,
                rule.evaluate(ctx(at6000, List.of(), Map.of("minAmount", 6000))));
    }

    // AUD-08: a present-but-malformed param override surfaces as
    // RuleEvaluationException from the rule (the engine records it Errored — D3),
    // never a silent default or a crash of the evaluation.
    @Test
    void malformedParamOverrideThrowsRuleEvaluationException() {
        var rule = rule(Map.of(
                "id", "high-value-new-merchant", "severity", "MEDIUM", "score", 20,
                "message", "new merchant high value",
                "signals", List.of("MERCHANT_HISTORY", "LAST_LOCATION"),
                "all", List.of(
                        Map.of("fact", "hasHistory", "op", "isTrue"),
                        Map.of("fact", "merchantKnown", "op", "isFalse"),
                        Map.of("fact", "amount", "op", "gte", "param", "minAmount", "value", 5000, "currency", "ZAR"))));
        var prior = List.of(txn("100.00", "ZAR", "MER-OLD", "ZA", "2026-12-12T10:00:00Z"));
        var subject = txn("6000.00", "ZAR", "MER-NEW", "ZA", "2026-12-13T10:00:00Z");
        assertThrows(com.druzod.fraud.engine.domain.rule.RuleEvaluationException.class,
                () -> rule.evaluate(ctx(subject, prior, Map.of("minAmount", "not-a-number"))));
    }

    // Phase B1 auth facts: counts respect type filter + window; within/minutes use event times.
    private static RuleContext ctxWithAuth(Transaction subject, java.util.List<com.druzod.fraud.engine.domain.model.AuthAttempt> auth) {
        var history = new SnapshotCustomerHistory(List.of(), subject.occurredAt(),
                subject.amount().currency(), auth, List.of(), List.of());
        return new RuleContext(subject, new MapRuleParameters(Map.of()), history);
    }

    private static com.druzod.fraud.engine.domain.model.AuthAttempt auth(
            com.druzod.fraud.engine.domain.model.AuthEventType type, String at) {
        return new com.druzod.fraud.engine.domain.model.AuthAttempt(
                com.druzod.fraud.engine.domain.model.EventId.of("0193f2a1-7c4e-7a3b-9f21-1d4c8e6b2a9" + (Math.abs(type.hashCode() % 10))),
                new CustomerId("CUST-1"), type, "dev-1", Instant.parse(at));
    }

    @Test
    void failedAttemptCountRespectsTypeAndWindow() {
        var failedRule = rule(Map.of(
                "id", "multiple-failed-logins", "severity", "HIGH", "score", 40, "message", "m",
                "signals", List.of("AUTH_EVENTS"),
                "all", List.of(Map.of("fact", "failedAttemptCount", "window", "PT10M",
                        "type", "LOGIN_FAILED", "op", "gte", "param", "minAttempts", "value", 5))));
        var subject = txn("100.00", "ZAR", "MER-1", "ZA", "2026-12-13T10:00:00Z");
        var attempts = List.of(
                auth(com.druzod.fraud.engine.domain.model.AuthEventType.LOGIN_FAILED, "2026-12-13T09:55:00Z"),
                auth(com.druzod.fraud.engine.domain.model.AuthEventType.LOGIN_FAILED, "2026-12-13T09:56:00Z"),
                auth(com.druzod.fraud.engine.domain.model.AuthEventType.LOGIN_FAILED, "2026-12-13T09:57:00Z"),
                auth(com.druzod.fraud.engine.domain.model.AuthEventType.LOGIN_FAILED, "2026-12-13T09:58:00Z"),
                auth(com.druzod.fraud.engine.domain.model.AuthEventType.LOGIN_FAILED, "2026-12-13T09:59:00Z"),
                auth(com.druzod.fraud.engine.domain.model.AuthEventType.PAYMENT_FAILED, "2026-12-13T09:59:30Z"),
                auth(com.druzod.fraud.engine.domain.model.AuthEventType.LOGIN_FAILED, "2026-12-13T09:00:00Z")); // outside PT10M
        assertTrue(fired(failedRule.evaluate(ctxWithAuth(subject, attempts))), "5 LOGIN_FAILED in window must fire");
        var fewer = attempts.subList(0, 4);
        assertInstanceOf(RuleOutcome.NotFired.class, failedRule.evaluate(ctxWithAuth(subject, fewer)));
    }

    @Test
    void authEventWithinAndMinutesSince() {
        var within = rule(Map.of(
                "id", "password-reset-then-payment", "severity", "HIGH", "score", 45, "message", "m",
                "signals", List.of("AUTH_EVENTS"),
                "all", List.of(
                        Map.of("fact", "authEventWithin", "window", "PT30M", "type", "PASSWORD_RESET", "op", "isTrue"),
                        Map.of("fact", "amount", "op", "gte", "param", "minAmount", "value", 5000, "currency", "ZAR"))));
        var subject = txn("6000.00", "ZAR", "MER-1", "ZA", "2026-12-13T10:00:00Z");
        var reset = auth(com.druzod.fraud.engine.domain.model.AuthEventType.PASSWORD_RESET, "2026-12-13T09:45:00Z");
        assertTrue(fired(within.evaluate(ctxWithAuth(subject, List.of(reset)))));
        var oldReset = auth(com.druzod.fraud.engine.domain.model.AuthEventType.PASSWORD_RESET, "2026-12-13T09:00:00Z");
        assertInstanceOf(RuleOutcome.NotFired.class, within.evaluate(ctxWithAuth(subject, List.of(oldReset))));

        var minutes = rule(Map.of(
                "id", "mins", "severity", "LOW", "score", 5, "message", "m",
                "signals", List.of("AUTH_EVENTS"),
                "all", List.of(Map.of("fact", "minutesSinceAuthEvent", "type", "PASSWORD_RESET",
                        "op", "lte", "value", 20))));
        assertTrue(fired(minutes.evaluate(ctxWithAuth(subject, List.of(reset))))); // 15 min ago
        assertInstanceOf(RuleOutcome.NotFired.class, minutes.evaluate(ctxWithAuth(subject, List.of())));
    }

    // Phase B2/C cross-customer + profile facts.
    private static RuleContext ctxFull(Transaction subject, List<Transaction> prior,
                                       List<Transaction> merchantPrior,
                                       List<com.druzod.fraud.engine.domain.model.DeviceCustomerRef> deviceUses) {
        var history = new SnapshotCustomerHistory(prior, subject.occurredAt(),
                subject.amount().currency(), List.of(), merchantPrior, deviceUses);
        return new RuleContext(subject, new MapRuleParameters(Map.of()), history);
    }

    @Test
    void merchantRecentCountAndSumWindowed() {
        var countRule = rule(Map.of(
                "id", "merchant-velocity-anomaly", "severity", "MEDIUM", "score", 35, "message", "m",
                "signals", List.of("MERCHANT_GLOBAL_STATS"),
                "all", List.of(Map.of("fact", "merchantRecentCount", "window", "PT1H",
                        "op", "gte", "param", "minCount", "value", 3))));
        var subject = txn("100.00", "ZAR", "MER-HOT", "ZA", "2026-12-13T10:00:00Z");
        var priors = List.of(
                txn("10.00", "ZAR", "MER-HOT", "ZA", "2026-12-13T09:30:00Z"),
                txn("20.00", "ZAR", "MER-HOT", "ZA", "2026-12-13T09:45:00Z"),
                txn("30.00", "ZAR", "MER-HOT", "ZA", "2026-12-13T09:59:00Z"),
                txn("99.00", "ZAR", "MER-HOT", "ZA", "2026-12-13T08:00:00Z")); // outside PT1H
        assertTrue(fired(countRule.evaluate(ctxFull(subject, List.of(), priors, List.of()))));

        var sumRule = rule(Map.of(
                "id", "merchant-sum", "severity", "MEDIUM", "score", 35, "message", "m",
                "signals", List.of("MERCHANT_GLOBAL_STATS"),
                "all", List.of(Map.of("fact", "merchantRecentSum", "window", "PT1H", "currency", "ZAR",
                        "op", "gte", "value", 60))));
        assertTrue(fired(sumRule.evaluate(ctxFull(subject, List.of(), priors, List.of())))); // 10+20+30=60
    }

    @Test
    void sharedDeviceCustomersExcludesSubjectAndRespectsWindow() {
        var deviceRule = rule(Map.of(
                "id", "shared-device-indicator", "severity", "HIGH", "score", 45, "message", "m",
                "signals", List.of("DEVICE_NETWORK"),
                "all", List.of(Map.of("fact", "sharedDeviceCustomerCount", "window", "P7D",
                        "op", "gte", "param", "minCustomers", "value", 3))));
        var subject = txn("100.00", "ZAR", "MER-1", "ZA", "2026-12-13T10:00:00Z");
        var at = Instant.parse("2026-12-12T10:00:00Z");
        var uses = List.of(
                new com.druzod.fraud.engine.domain.model.DeviceCustomerRef(new CustomerId("OTHER-1"), at),
                new com.druzod.fraud.engine.domain.model.DeviceCustomerRef(new CustomerId("OTHER-2"), at),
                new com.druzod.fraud.engine.domain.model.DeviceCustomerRef(new CustomerId("OTHER-3"), at),
                new com.druzod.fraud.engine.domain.model.DeviceCustomerRef(new CustomerId("OTHER-1"), at.plusSeconds(60)), // dup customer
                new com.druzod.fraud.engine.domain.model.DeviceCustomerRef(new CustomerId("CUST-1"), at), // subject themself
                new com.druzod.fraud.engine.domain.model.DeviceCustomerRef(new CustomerId("OTHER-OLD"), at.minus(Duration.ofDays(30)))); // outside P7D
        assertTrue(fired(deviceRule.evaluate(ctxFull(subject, List.of(), List.of(), uses))));
    }

    @Test
    void countryShareAndMerchantConcentration() {
        var subject = txn("24000.00", "ZAR", "MER-A", "ZA", "2026-12-13T10:00:00Z");
        var priors = new java.util.ArrayList<Transaction>();
        for (int i = 0; i < 10; i++) {
            priors.add(txn("100.00", "ZAR", "MER-A", "ZA", "2026-12-12T10:" + (i < 10 ? "0" + i : i) + ":00Z"));
        }
        priors.add(txn("100.00", "ZAR", "MER-B", "GB", "2026-12-12T11:00:00Z")); // GB share 1/11 ≈ 0.0909
        var shareRule = rule(Map.of(
                "id", "unusual-country-share", "severity", "LOW", "score", 25, "message", "m",
                "signals", List.of("RECENT_TRANSACTIONS"),
                "all", List.of(
                        Map.of("fact", "countryShare", "window", "P30D", "op", "lt", "param", "maxShare", "value", 0.1),
                        Map.of("fact", "historyCount", "window", "P30D", "op", "gte", "value", 5))));
        // ZA subject: share 0.9 → not < 0.1 → no fire
        assertInstanceOf(RuleOutcome.NotFired.class, shareRule.evaluate(ctxFull(subject, priors, List.of(), List.of())));
        var gbSubject = txn("24000.00", "ZAR", "MER-A", "GB", "2026-12-13T10:00:00Z");
        assertTrue(fired(shareRule.evaluate(ctxFull(gbSubject, priors, List.of(), List.of())))); // GB share 1/11 < 0.1

        var concentration = rule(Map.of(
                "id", "beneficiary-concentration", "severity", "MEDIUM", "score", 35, "message", "m",
                "signals", List.of("RECENT_TRANSACTIONS"),
                "all", List.of(
                        Map.of("fact", "merchantConcentration", "window", "PT24H", "op", "gte", "param", "minShare", "value", 0.8),
                        Map.of("fact", "recentSum", "window", "PT24H", "op", "gte", "value", 20000, "currency", "ZAR"))));
        // priors within PT24H of subject (Dec13 10:00): all Dec12 10:0x are >24h? Dec12 10:00 → Dec13 10:00 = exactly 24h; within() includes >= from.
        var concPriors = List.of(
                txn("9000.00", "ZAR", "MER-A", "ZA", "2026-12-13T09:00:00Z"),
                txn("9000.00", "ZAR", "MER-A", "ZA", "2026-12-13T09:30:00Z"),
                txn("9000.00", "ZAR", "MER-A", "ZA", "2026-12-13T09:45:00Z"),
                txn("500.00", "ZAR", "MER-B", "ZA", "2026-12-13T09:15:00Z"));
        assertTrue(fired(concentration.evaluate(ctxFull(subject, concPriors, List.of(), List.of())))); // 27000/27500 = 0.98
    }

    @Test
    void amountVsMedianAbsentIsNotFiredNeverThrows() {
        var rule = rule(Map.of(
                "id", "spike", "severity", "HIGH", "score", 30, "message", "spike",
                "signals", List.of("BASELINE_STATS"),
                "all", List.of(Map.of("fact", "amountVsMedian", "op", "gt", "value", 8, "window", "P30D"))));
        var subject = txn("1000.00", "ZAR", "MER-1", "ZA", "2026-12-13T10:00:00Z");
        assertInstanceOf(RuleOutcome.NotFired.class, rule.evaluate(ctx(subject, List.of(), Map.of())));
        var prior = new java.util.ArrayList<Transaction>();
        for (int i = 0; i < 10; i++) {
            prior.add(txn("100.00", "ZAR", "MER-1", "ZA", "2026-12-1" + (i % 10) + "T10:00:00Z"));
        }
        assertTrue(fired(rule.evaluate(ctx(subject, prior, Map.of()))),
                "1000 / median 100 = 10x > 8 must fire");
    }

    @Test
    void structuringCountFactCountsInBandPriors() {
        var rule = rule(Map.of(
                "id", "struct", "severity", "HIGH", "score", 40, "message", "structuring",
                "signals", List.of("RECENT_TRANSACTIONS"),
                "all", List.of(Map.of("fact", "structuringCount", "window", "PT24H",
                        "threshold", 25000, "bandPercent", 10, "currency", "ZAR", "op", "gte", "value", 2))));
        var subject = txn("24000.00", "ZAR", "MER-1", "ZA", "2026-12-13T12:00:00Z");
        var inBand = List.of(
                txn("24000.00", "ZAR", "MER-1", "ZA", "2026-12-13T10:00:00Z"),
                txn("23000.00", "ZAR", "MER-1", "ZA", "2026-12-13T11:00:00Z"),
                txn("100.00", "ZAR", "MER-1", "ZA", "2026-12-13T11:30:00Z")); // out of band
        assertTrue(fired(rule.evaluate(ctx(subject, inBand, Map.of()))));
        assertInstanceOf(RuleOutcome.NotFired.class,
                rule.evaluate(ctx(subject, inBand.subList(0, 1), Map.of())));
    }

    @Test
    void anyCombinatorAndCountryChangedWithin() {
        var rule = rule(Map.of(
                "id", "geo", "severity", "CRITICAL", "score", 45, "message", "geo",
                "signals", List.of("LAST_LOCATION"),
                "any", List.of(
                        Map.of("fact", "countryChangedWithin", "window", "PT2H", "op", "isTrue"),
                        Map.of("fact", "country", "op", "in", "values", List.of("KP", "IR")))));
        var prior = List.of(txn("10.00", "ZAR", "MER-1", "GB", "2026-12-13T10:00:00Z"));
        var moved = txn("10.00", "ZAR", "MER-1", "US", "2026-12-13T10:30:00Z");
        var blocked = txn("10.00", "ZAR", "MER-1", "KP", "2026-12-13T14:00:00Z");
        var calm = txn("10.00", "ZAR", "MER-1", "GB", "2026-12-13T10:30:00Z");
        assertTrue(fired(rule.evaluate(ctx(moved, prior, Map.of()))));
        assertTrue(fired(rule.evaluate(ctx(blocked, prior, Map.of()))));
        assertInstanceOf(RuleOutcome.NotFired.class, rule.evaluate(ctx(calm, prior, Map.of())));
    }


    @Test
    void channelChangedAndDuplicateAmountMerchantFacts() {
        var channelRule = rule(Map.of(
                "id", "unusual-channel", "severity", "LOW", "score", 20, "message", "channel changed",
                "signals", List.of("LAST_LOCATION"),
                "all", List.of(
                        Map.of("fact", "hasHistory", "op", "isTrue"),
                        Map.of("fact", "channelChanged", "op", "isTrue"))));
        var priorCard = txnAt("10.00", "MER-1", "ZA", "2026-12-13T10:00:00Z", Channel.CARD_PRESENT);
        var online = txnAt("10.00", "MER-1", "ZA", "2026-12-13T10:05:00Z", Channel.ONLINE_TRANSFER);
        var sameChannel = txnAt("10.00", "MER-1", "ZA", "2026-12-13T10:05:00Z", Channel.CARD_PRESENT);
        assertTrue(fired(channelRule.evaluate(ctx(online, List.of(priorCard), Map.of()))));
        assertInstanceOf(RuleOutcome.NotFired.class,
                channelRule.evaluate(ctx(sameChannel, List.of(priorCard), Map.of())));

        var dupRule = rule(Map.of(
                "id", "duplicate-transaction-indicator", "severity", "HIGH", "score", 40, "message", "dup",
                "signals", List.of("RECENT_TRANSACTIONS"),
                "all", List.of(Map.of("fact", "duplicateAmountMerchantCount", "window", "PT5M",
                        "op", "gte", "value", 1))));
        var first = txnAt("250.00", "MER-DUP", "ZA", "2026-12-13T10:00:00Z", Channel.CARD_PRESENT);
        var second = txnAt("250.00", "MER-DUP", "ZA", "2026-12-13T10:02:00Z", Channel.CARD_PRESENT);
        var differentAmount = txnAt("251.00", "MER-DUP", "ZA", "2026-12-13T10:02:00Z", Channel.CARD_PRESENT);
        assertTrue(fired(dupRule.evaluate(ctx(second, List.of(first), Map.of()))));
        assertInstanceOf(RuleOutcome.NotFired.class,
                dupRule.evaluate(ctx(differentAmount, List.of(first), Map.of())));
    }

    @Test
    void habitualHourFactUsesPriorHours() {
        var rule = rule(Map.of(
                "id", "unusual-transaction-time", "severity", "LOW", "score", 15, "message", "odd hour",
                "signals", List.of("BASELINE_STATS"),
                "all", List.of(
                        Map.of("fact", "hasHistory", "op", "isTrue"),
                        Map.of("fact", "habitualHour", "op", "isFalse"))));
        var prior = List.of(
                txn("10.00", "ZAR", "MER-1", "ZA", "2026-12-10T10:00:00Z"),
                txn("10.00", "ZAR", "MER-1", "ZA", "2026-12-11T10:00:00Z"));
        var night = txn("10.00", "ZAR", "MER-1", "ZA", "2026-12-13T02:00:00Z");
        var morning = txn("10.00", "ZAR", "MER-1", "ZA", "2026-12-13T10:00:00Z");
        assertTrue(fired(rule.evaluate(ctx(night, prior, Map.of()))));
        assertInstanceOf(RuleOutcome.NotFired.class, rule.evaluate(ctx(morning, prior, Map.of())));
    }

    private static Transaction txnAt(String amount, String merchant, String country,
                                     String occurredAt, Channel channel) {
        return new Transaction(new TransactionId(UUID.randomUUID()), "EXT-" + UUID.randomUUID(),
                new CustomerId("CUST-1"), new Money(new BigDecimal(amount), "ZAR"),
                new MerchantId(merchant), "5812", new CountryCode(country),
                channel, "dev-1", TransactionCategory.ENTERTAINMENT, Instant.parse(occurredAt));
    }

    @Test
    void invalidSpecsFailFastAtLoad() {
        var unknownFact = Map.of("id", "x", "severity", "LOW", "score", 1, "message", "m",
                "all", List.of(Map.of("fact", "nonsense", "op", "eq", "value", 1)));
        assertThrows(IllegalArgumentException.class, () -> DeclarativeRuleSpec.fromMap(unknownFact));
        var missingWindow = Map.of("id", "x", "severity", "LOW", "score", 1, "message", "m",
                "all", List.of(Map.of("fact", "recentCount", "op", "gt", "value", 5)));
        assertThrows(IllegalArgumentException.class, () -> DeclarativeRuleSpec.fromMap(missingWindow));
        var badSeverity = Map.of("id", "x", "severity", "HUGE", "score", 1, "message", "m",
                "all", List.of(Map.of("fact", "amount", "op", "gt", "value", 5)));
        assertThrows(IllegalArgumentException.class, () -> DeclarativeRuleSpec.fromMap(badSeverity));
    }
}
