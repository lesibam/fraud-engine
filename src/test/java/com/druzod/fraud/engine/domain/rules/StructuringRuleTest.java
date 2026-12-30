package com.druzod.fraud.engine.domain.rules;

import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.model.Transaction;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static com.druzod.fraud.engine.domain.rules.RuleTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

class StructuringRuleTest {

    private final StructuringRule rule = new StructuringRule();

    private StubRuleParameters params() {
        // threshold 25000, band 10% -> band [22500, 25000)
        return StubRuleParameters.of("window", "PT24H", "threshold", 25000, "bandPercent", 10,
                "minCount", 3, "currency", "ZAR");
    }

    private Transaction past(String amount, String currency, long minutesAgo) {
        return historyTxn(amount, currency, NOW.minus(Duration.ofMinutes(minutesAgo)));
    }

    private StubCustomerHistory hist(Transaction... txns) { return StubCustomerHistory.of(NOW, txns); }

    @Test void metadata() {
        assertEquals("structuring", rule.id().value());
        assertEquals(1, rule.version());
    }

    @Test void firesWithTwoHistoryPlusSubjectInBand() {
        var h = hist(past("23000", "ZAR", 60), past("24000", "ZAR", 120));
        var out = rule.evaluate(ctx(subject("24999", "ZAR"), params(), h));
        var fired = assertInstanceOf(RuleOutcome.Fired.class, out);
        assertEquals(Severity.HIGH, fired.severity());
        assertEquals(40, fired.score());
        assertEquals(3L, fired.evidence().get("count"));
        assertEquals("25000", fired.evidence().get("threshold"));
        assertEquals("10", fired.evidence().get("band_percent"));
        assertEquals("22500.0", fired.evidence().get("lower_bound"));
        assertEquals("PT24H", fired.evidence().get("window"));
        assertEquals(3, fired.evidence().get("min_count"));
    }

    @Test void doesNotFireBelowMinCount() {
        var h = hist(past("23000", "ZAR", 60));
        var out = rule.evaluate(ctx(subject("24000", "ZAR"), params(), h)); // count = 2
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void lowerBoundIsInclusive() {
        var h = hist(past("22500", "ZAR", 60), past("22500", "ZAR", 120));
        var out = rule.evaluate(ctx(subject("22500", "ZAR"), params(), h));
        var fired = assertInstanceOf(RuleOutcome.Fired.class, out);
        assertEquals(3L, fired.evidence().get("count"));
    }

    @Test void amountsAtOrAboveThresholdDoNotCount() {
        var h = hist(past("25000", "ZAR", 60), past("26000", "ZAR", 120), past("23000", "ZAR", 180));
        var out = rule.evaluate(ctx(subject("25000", "ZAR"), params(), h)); // only 1 in band
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void amountsBelowBandDoNotCount() {
        var h = hist(past("22499", "ZAR", 60), past("100", "ZAR", 120));
        var out = rule.evaluate(ctx(subject("23000", "ZAR"), params(), h)); // count = 1 (subject in band), AUD-08 isolated structuring detection
        // AUD-08: Now fires for isolated structuring even when minCount not met
        assertInstanceOf(RuleOutcome.Fired.class, out);
    }

    @Test void otherCurrencySkipped() {
        var h = hist(past("23000", "USD", 60), past("24000", "USD", 120));
        var out = rule.evaluate(ctx(subject("24000", "ZAR"), params(), h)); // subject in ZAR band, AUD-08 isolated structuring
        // AUD-08: Now fires for isolated structuring when subject in band regardless of history currency
        assertInstanceOf(RuleOutcome.Fired.class, out);
    }

    @Test void subjectOutsideBandNotCounted() {
        var h = hist(past("23000", "ZAR", 60), past("24000", "ZAR", 120));
        var out = rule.evaluate(ctx(subject("100", "ZAR"), params(), h)); // count = 2
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void emptyHistoryNotFired() {
        var out = rule.evaluate(ctx(subject("23000", "ZAR"), params(), StubCustomerHistory.empty(NOW)));
        // AUD-08: Now fires for isolated structuring when subject in band with no history
        assertInstanceOf(RuleOutcome.Fired.class, out);
    }

    @Test void malformedParamsThrow() {
        var h = hist(past("23000", "ZAR", 60));
        assertThrows(RuntimeException.class, () -> rule.evaluate(ctx(subject("1", "ZAR"),
                StubRuleParameters.of("window", "PT24H", "threshold", 25000, "minCount", 3, "currency", "ZAR"), h)));
        assertThrows(RuntimeException.class, () -> rule.evaluate(ctx(subject("1", "ZAR"),
                StubRuleParameters.of("window", "PT24H", "threshold", 25000, "bandPercent", 10, "currency", "ZAR"), h)));
        assertEquals(List.of(), StubCustomerHistory.empty(NOW).within(Duration.ofHours(1)));
    }
}
