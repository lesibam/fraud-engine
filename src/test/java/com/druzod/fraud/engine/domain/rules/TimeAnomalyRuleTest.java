package com.druzod.fraud.engine.domain.rules;

import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.model.Transaction;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;
import com.druzod.fraud.engine.domain.rule.Signal;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static com.druzod.fraud.engine.domain.rules.RuleTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

/** AUD-10 time-of-day behavioural anomaly via the baseline-stats signal. */
class TimeAnomalyRuleTest {

    private final TimeAnomalyRule rule = new TimeAnomalyRule();

    private static final Set<Integer> BUSINESS_HOURS = Set.of(9, 10, 11, 12, 13, 14, 15, 16, 17);

    private Transaction at(String isoInstant) {
        return txn("100", "ZAR", "MER-100", "5812", "ZA", Instant.parse(isoInstant));
    }

    private StubCustomerHistory hist(Set<Integer> habitualHours) {
        return StubCustomerHistory.withSignals(NOW, habitualHours, List.of());
    }

    private StubRuleParameters params() {
        return StubRuleParameters.of();
    }

    @Test void metadata() {
        assertEquals("time-anomaly", rule.id().value());
        assertEquals(1, rule.version());
        assertEquals(Set.of(Signal.BASELINE_STATS), rule.requiredSignals());
    }

    @Test void noHabitualHoursDoesNotFire() {
        var out = rule.evaluate(ctx(at("2026-12-11T02:00:00Z"), params(), hist(Set.of())));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void defaultHistoryDoesNotFire() {
        var out = rule.evaluate(ctx(at("2026-12-11T02:00:00Z"), params(), StubCustomerHistory.empty(NOW)));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void insideHabitualHoursDoesNotFire() {
        var out = rule.evaluate(ctx(at("2026-12-11T12:00:00Z"), params(), hist(BUSINESS_HOURS)));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void atHabitualBoundaryDoesNotFire() {
        var out = rule.evaluate(ctx(at("2026-12-11T09:00:00Z"), params(), hist(BUSINESS_HOURS)));
        assertInstanceOf(RuleOutcome.NotFired.class, out);

        var out2 = rule.evaluate(ctx(at("2026-12-11T17:00:00Z"), params(), hist(BUSINESS_HOURS)));
        assertInstanceOf(RuleOutcome.NotFired.class, out2);
    }

    @Test void outsideHabitualDaytimeFiresWithBaseScore() {
        var out = rule.evaluate(ctx(at("2026-12-11T19:00:00Z"), params(), hist(BUSINESS_HOURS)));
        var fired = assertInstanceOf(RuleOutcome.Fired.class, out);
        assertEquals(Severity.MEDIUM, fired.severity());
        assertEquals(30, fired.score());
        assertEquals(19, fired.evidence().get("transaction_hour"));
        assertEquals(9, fired.evidence().get("habitual_hours"));
        assertEquals(9, fired.evidence().get("min_habitual_hour"));
        assertEquals(17, fired.evidence().get("max_habitual_hour"));
        assertEquals(false, fired.evidence().get("is_night_hour"));
        assertEquals(1.0, fired.evidence().get("hour_deviation"));
        assertEquals("baseline_stats", fired.evidence().get("signal"));
        assertTrue(fired.reason().contains("19:00 UTC"));
        assertFalse(fired.reason().contains("(night hour)"));
    }

    @Test void earlyMorningOutsideHabitualFiresWithHigherScore() {
        var out = rule.evaluate(ctx(at("2026-12-11T02:00:00Z"), params(), hist(BUSINESS_HOURS)));
        var fired = assertInstanceOf(RuleOutcome.Fired.class, out);
        assertEquals(Severity.MEDIUM, fired.severity());
        assertEquals(40, fired.score());
        assertEquals(2, fired.evidence().get("transaction_hour"));
        assertEquals(true, fired.evidence().get("is_night_hour"));
        assertTrue(fired.reason().contains("(night hour)"));
    }

    @Test void lateNightOutsideHabitualFiresWithHigherScore() {
        var out = rule.evaluate(ctx(at("2026-12-11T23:00:00Z"), params(), hist(BUSINESS_HOURS)));
        var fired = assertInstanceOf(RuleOutcome.Fired.class, out);
        assertEquals(40, fired.score());
        assertEquals(23, fired.evidence().get("transaction_hour"));
        assertEquals(true, fired.evidence().get("is_night_hour"));
    }

    @Test void fiveAmCountsAsNightHour() {
        var out = rule.evaluate(ctx(at("2026-12-11T05:00:00Z"), params(), hist(BUSINESS_HOURS)));
        var fired = assertInstanceOf(RuleOutcome.Fired.class, out);
        assertEquals(40, fired.score());
        assertEquals(true, fired.evidence().get("is_night_hour"));
    }

    @Test void sixAmOutsideHabitualIsDaytimeAnomaly() {
        var out = rule.evaluate(ctx(at("2026-12-11T06:00:00Z"), params(), hist(BUSINESS_HOURS)));
        var fired = assertInstanceOf(RuleOutcome.Fired.class, out);
        assertEquals(30, fired.score());
        assertEquals(false, fired.evidence().get("is_night_hour"));
    }

    @Test void nightHourInsideHabitualPatternDoesNotFire() {
        var nightHabitual = Set.of(22, 23, 0, 1, 2);
        var out = rule.evaluate(ctx(at("2026-12-11T02:00:00Z"), params(), hist(nightHabitual)));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }
}
