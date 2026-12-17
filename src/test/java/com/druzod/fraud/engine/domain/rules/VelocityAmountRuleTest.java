package com.druzod.fraud.engine.domain.rules;

import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.model.Transaction;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static com.druzod.fraud.engine.domain.rules.RuleTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

class VelocityAmountRuleTest {

    private final VelocityAmountRule rule = new VelocityAmountRule();

    private StubRuleParameters params() {
        return StubRuleParameters.of("window", "PT1H", "maxAmount", 50000, "currency", "ZAR");
    }

    private StubCustomerHistory hist(Transaction... txns) { return StubCustomerHistory.of(NOW, txns); }

    @Test void metadata() {
        assertEquals("velocity-amount", rule.id().value());
        assertEquals(1, rule.version());
    }

    @Test void firesWhenSumPlusSubjectExceedsCeiling() {
        var h = hist(historyTxn("30000", "ZAR", NOW.minus(Duration.ofMinutes(10))),
                historyTxn("15000", "ZAR", NOW.minus(Duration.ofMinutes(20))));
        var out = rule.evaluate(ctx(subject("6000", "ZAR"), params(), h)); // 51000 > 50000
        var fired = assertInstanceOf(RuleOutcome.Fired.class, out);
        assertEquals(Severity.HIGH, fired.severity());
        assertEquals(30, fired.score());
        assertEquals("51000.0000", fired.evidence().get("total_amount"));
        assertEquals("50000.0000", fired.evidence().get("max_amount"));
        assertEquals("PT1H", fired.evidence().get("window"));
    }

    @Test void doesNotFireAtExactBoundary() {
        var h = hist(historyTxn("30000", "ZAR", NOW.minus(Duration.ofMinutes(10))),
                historyTxn("10000", "ZAR", NOW.minus(Duration.ofMinutes(20))));
        var out = rule.evaluate(ctx(subject("10000", "ZAR"), params(), h)); // exactly 50000
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void doesNotFireBelowCeiling() {
        var h = hist(historyTxn("100", "ZAR", NOW.minus(Duration.ofMinutes(10))));
        var out = rule.evaluate(ctx(subject("100", "ZAR"), params(), h));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void emptyHistoryNotFiredEvenIfSubjectLarge() {
        var out = rule.evaluate(ctx(subject("999999", "ZAR"), params(), StubCustomerHistory.empty(NOW)));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    // AUD-01 (behaviour change, justified): mixed-currency history previously threw
    // IllegalArgumentException on every evaluation (rule permanently Errored). Now
    // only the subject currency is summed; other currencies are skipped.
    @Test void mixedCurrencyHistorySumsSubjectCurrencyOnly() {
        var h = new StubCustomerHistory(NOW, "ZAR", List.of(
                historyTxn("40000", "USD", NOW.minus(Duration.ofMinutes(5))),
                historyTxn("30000", "ZAR", NOW.minus(Duration.ofMinutes(10)))));
        var out = rule.evaluate(ctx(subject("25000", "ZAR"), params(), h)); // 30000+25000=55000 > 50000 (USD excluded)
        var fired = assertInstanceOf(RuleOutcome.Fired.class, out);
        assertEquals("55000.0000", fired.evidence().get("total_amount"));
    }

    @Test void foreignCurrencyOnlyHistoryDoesNotThrowOrFire() {
        var h = new StubCustomerHistory(NOW, "ZAR", List.of(
                historyTxn("100", "USD", NOW.minus(Duration.ofMinutes(10)))));
        var out = rule.evaluate(ctx(subject("100", "ZAR"), params(), h));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    // Phase B/C: CustomerHistory defaults for the new signal accessors (stub inherits them).
    @Test void phaseBSignalDefaultsAreEmptyOnStub() {
        var h = StubCustomerHistory.empty(NOW);
        assertTrue(h.authAttempts().isEmpty());
        assertTrue(h.merchantPrior().isEmpty());
        assertTrue(h.deviceUses().isEmpty());
    }

    @Test void malformedParamsThrow() {
        var h = hist(historyTxn("1", "ZAR", NOW.minus(Duration.ofMinutes(1))));
        assertThrows(RuntimeException.class, () -> rule.evaluate(ctx(subject("1", "ZAR"),
                StubRuleParameters.of("window", "PT1H", "currency", "ZAR"), h)));
        assertThrows(RuntimeException.class, () -> rule.evaluate(ctx(subject("1", "ZAR"),
                StubRuleParameters.of("window", "PT1H", "maxAmount", 50000), h)));
        assertEquals(List.of(), h.within(Duration.ofMinutes(0)));
    }
}
