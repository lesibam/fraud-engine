package com.druzod.fraud.engine.domain.rules;

import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static com.druzod.fraud.engine.domain.rules.RuleTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

class ImpossibleTravelRuleTest {

    private final ImpossibleTravelRule rule = new ImpossibleTravelRule();

    private StubRuleParameters params() {
        return StubRuleParameters.of("minTravelTime", "PT2H", "exemptCountries", List.of("ZA", "LS", "SZ"));
    }

    @Test void metadata() {
        assertEquals("impossible-travel", rule.id().value());
        assertEquals(45, assertInstanceOf(RuleOutcome.Fired.class,
                rule.evaluate(ctx(subject("10", "ZAR", "MER-1", "5812", "FR"), params(),
                        StubCustomerHistory.of(NOW, historyTxn("10", "ZAR", "MER-1", "DE", NOW.minus(Duration.ofMinutes(30))))))).score());
    }

    @Test void firesOnFastCountryChange() {
        var h = StubCustomerHistory.of(NOW, historyTxn("10", "ZAR", "MER-1", "DE", NOW.minus(Duration.ofMinutes(30))));
        var out = rule.evaluate(ctx(subject("10", "ZAR", "MER-1", "5812", "FR"), params(), h));
        var fired = assertInstanceOf(RuleOutcome.Fired.class, out);
        assertEquals(Severity.CRITICAL, fired.severity());
        assertEquals("DE", fired.evidence().get("prev_country"));
        assertEquals("FR", fired.evidence().get("current_country"));
        assertEquals("PT30M", fired.evidence().get("elapsed"));
        assertEquals(NOW.minus(Duration.ofMinutes(30)).toString(), fired.evidence().get("prev_at"));
    }

    @Test void doesNotFireWhenElapsedEqualsMinTravelTime() {
        var h = StubCustomerHistory.of(NOW, historyTxn("10", "ZAR", "MER-1", "DE", NOW.minus(Duration.ofHours(2))));
        var out = rule.evaluate(ctx(subject("10", "ZAR", "MER-1", "5812", "FR"), params(), h));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void doesNotFireWhenSameCountry() {
        var h = StubCustomerHistory.of(NOW, historyTxn("10", "ZAR", "MER-1", "FR", NOW.minus(Duration.ofMinutes(1))));
        var out = rule.evaluate(ctx(subject("10", "ZAR", "MER-1", "5812", "FR"), params(), h));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    // AUD-07 (behaviour change, justified): exemption now requires BOTH endpoints in
    // the regional zone. ZA→FR previously never fired (either-side exemption).
    @Test void exemptPreviousCountryAloneNowFires() {
        var h = StubCustomerHistory.of(NOW, historyTxn("10", "ZAR", "MER-1", "ZA", NOW.minus(Duration.ofMinutes(1))));
        var out = rule.evaluate(ctx(subject("10", "ZAR", "MER-1", "5812", "FR"), params(), h));
        assertInstanceOf(RuleOutcome.Fired.class, out);
    }

    @Test void exemptCurrentCountryAloneNowFires() {
        var h = StubCustomerHistory.of(NOW, historyTxn("10", "ZAR", "MER-1", "DE", NOW.minus(Duration.ofMinutes(1))));
        var out = rule.evaluate(ctx(subject("10", "ZAR", "MER-1", "5812", "ZA"), params(), h));
        assertInstanceOf(RuleOutcome.Fired.class, out);
    }

    @Test void zaToUsFastFires() {
        var h = StubCustomerHistory.of(NOW, historyTxn("10", "ZAR", "MER-1", "ZA", NOW.minus(Duration.ofMinutes(30))));
        var out = rule.evaluate(ctx(subject("10", "ZAR", "MER-1", "5812", "US"), params(), h));
        assertInstanceOf(RuleOutcome.Fired.class, out);
    }

    @Test void zaToLsBothExemptStaysExempt() {
        var h = StubCustomerHistory.of(NOW, historyTxn("10", "ZAR", "MER-1", "ZA", NOW.minus(Duration.ofMinutes(1))));
        var out = rule.evaluate(ctx(subject("10", "ZAR", "MER-1", "5812", "LS"), params(), h));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void gbToZaFastFires() {
        var h = StubCustomerHistory.of(NOW, historyTxn("10", "ZAR", "MER-1", "GB", NOW.minus(Duration.ofMinutes(30))));
        var out = rule.evaluate(ctx(subject("10", "ZAR", "MER-1", "5812", "ZA"), params(), h));
        assertInstanceOf(RuleOutcome.Fired.class, out);
    }

    @Test void noPreviousTransactionNotFired() {
        var out = rule.evaluate(ctx(subject("10", "ZAR", "MER-1", "5812", "FR"), params(), StubCustomerHistory.empty(NOW)));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void negativeElapsedFires() {
        var h = StubCustomerHistory.of(NOW, historyTxn("10", "ZAR", "MER-1", "DE", NOW.plus(Duration.ofMinutes(10))));
        var out = rule.evaluate(ctx(subject("10", "ZAR", "MER-1", "5812", "FR"), params(), h));
        assertInstanceOf(RuleOutcome.Fired.class, out);
    }

    @Test void malformedParamsThrow() {
        var h = StubCustomerHistory.of(NOW, historyTxn("10", "ZAR", "MER-1", "DE", NOW.minus(Duration.ofMinutes(1))));
        assertThrows(RuntimeException.class, () -> rule.evaluate(ctx(subject("10", "ZAR"), StubRuleParameters.of("exemptCountries", List.of("ZA")), h)));
        assertThrows(RuntimeException.class, () -> rule.evaluate(ctx(subject("10", "ZAR"), StubRuleParameters.of("minTravelTime", "PT2H"), h)));
    }
}
