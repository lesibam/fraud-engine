package com.druzod.fraud.engine.domain.rules;

import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static com.druzod.fraud.engine.domain.rules.RuleTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

class VelocityCountRuleTest {

    private final VelocityCountRule rule = new VelocityCountRule();

    private StubRuleParameters params() {
        return StubRuleParameters.of("window", "PT10M", "maxCount", 5);
    }

    private StubCustomerHistory history(int countInWindow) {
        var txns = new java.util.ArrayList<com.druzod.fraud.engine.domain.model.Transaction>();
        for (int i = 0; i < countInWindow; i++) {
            txns.add(historyTxn("10", "ZAR", NOW.minus(Duration.ofMinutes(1 + i))));
        }
        // one old txn outside the window
        txns.add(historyTxn("10", "ZAR", NOW.minus(Duration.ofHours(2))));
        return StubCustomerHistory.of(NOW, txns.toArray(new com.druzod.fraud.engine.domain.model.Transaction[0]));
    }

    @Test void metadata() {
        assertEquals("velocity-count", rule.id().value());
        assertEquals(1, rule.version());
        assertEquals(1, rule.requiredSignals().size());
    }

    @Test void firesAboveMaxCount() {
        var out = rule.evaluate(ctx(subject("10", "ZAR"), params(), history(5))); // 5 + subject = 6 > 5
        var fired = assertInstanceOf(RuleOutcome.Fired.class, out);
        assertEquals(Severity.MEDIUM, fired.severity());
        assertEquals(25, fired.score());
        assertEquals(6L, fired.evidence().get("count"));
        assertEquals(5, fired.evidence().get("max_count"));
        assertEquals("PT10M", fired.evidence().get("window"));
    }

    @Test void doesNotFireAtExactBoundary() {
        var out = rule.evaluate(ctx(subject("10", "ZAR"), params(), history(4))); // 4 + 1 = 5, not > 5
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void doesNotFireBelowLimit() {
        var out = rule.evaluate(ctx(subject("10", "ZAR"), params(), history(1)));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void emptyHistoryNotFired() {
        var out = rule.evaluate(ctx(subject("10", "ZAR"), params(), StubCustomerHistory.empty(NOW)));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void malformedParamsThrow() {
        assertThrows(RuntimeException.class,
                () -> rule.evaluate(ctx(subject("10", "ZAR"), StubRuleParameters.of("maxCount", 5), history(1))));
        assertThrows(RuntimeException.class,
                () -> rule.evaluate(ctx(subject("10", "ZAR"), StubRuleParameters.of("window", "PT10M"), history(1))));
    }
}
