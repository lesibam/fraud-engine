package com.druzod.fraud.engine.domain.rules;

import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.model.Transaction;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static com.druzod.fraud.engine.domain.rules.RuleTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

class SpendingSpikeRuleTest {

    private final SpendingSpikeRule rule = new SpendingSpikeRule();

    private StubRuleParameters params() {
        return StubRuleParameters.of("window", "P30D", "multiplier", 8, "minHistoryCount", 10);
    }

    /** n history txns of {@code amount} each, 1 day apart back from subject. */
    private StubCustomerHistory history(int n, String amount) {
        List<Transaction> txns = new ArrayList<>();
        for (int i = 1; i <= n; i++) txns.add(historyTxn(amount, "ZAR", NOW.minus(Duration.ofDays(i))));
        return StubCustomerHistory.of(NOW, txns.toArray(new Transaction[0]));
    }

    @Test void metadata() {
        assertEquals("spending-spike", rule.id().value());
        assertEquals(1, rule.version());
    }

    @Test void firesAboveEightTimesMedian() {
        var out = rule.evaluate(ctx(subject("800.0001", "ZAR"), params(), history(10, "100")));
        var fired = assertInstanceOf(RuleOutcome.Fired.class, out);
        assertEquals(Severity.HIGH, fired.severity());
        assertEquals(30, fired.score());
        assertEquals("100.0000", fired.evidence().get("median_amount"));
        assertEquals("800.0000", fired.evidence().get("threshold_amount"));
        assertEquals(10L, fired.evidence().get("history_count"));
    }

    @Test void doesNotFireAtExactBoundary() {
        var out = rule.evaluate(ctx(subject("800", "ZAR"), params(), history(10, "100")));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void doesNotFireBelowThreshold() {
        var out = rule.evaluate(ctx(subject("500", "ZAR"), params(), history(10, "100")));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void insufficientHistoryCountNotFired() {
        var out = rule.evaluate(ctx(subject("99999", "ZAR"), params(), history(9, "100")));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void emptyHistoryNotFired() {
        var out = rule.evaluate(ctx(subject("99999", "ZAR"), params(), StubCustomerHistory.empty(NOW)));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void malformedParamsThrow() {
        assertThrows(RuntimeException.class, () -> rule.evaluate(ctx(subject("1", "ZAR"),
                StubRuleParameters.of("window", "P30D", "minHistoryCount", 10), history(10, "100"))));
        assertThrows(RuntimeException.class, () -> rule.evaluate(ctx(subject("1", "ZAR"),
                StubRuleParameters.of("window", "P30D", "multiplier", 8), history(10, "100"))));
        assertThrows(RuntimeException.class, () -> rule.evaluate(ctx(subject("1", "ZAR"),
                StubRuleParameters.of("multiplier", 8, "minHistoryCount", 10), history(10, "100"))));
    }
}
