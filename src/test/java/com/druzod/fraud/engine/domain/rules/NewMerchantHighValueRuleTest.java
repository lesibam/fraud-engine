package com.druzod.fraud.engine.domain.rules;

import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static com.druzod.fraud.engine.domain.rules.RuleTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

class NewMerchantHighValueRuleTest {

    private final NewMerchantHighValueRule rule = new NewMerchantHighValueRule();

    private StubRuleParameters params() {
        return StubRuleParameters.of("minAmount", 5000, "currency", "ZAR");
    }

    private StubCustomerHistory historyWith(String merchant) {
        return StubCustomerHistory.of(NOW,
                historyTxn("10", "ZAR", merchant, "ZA", NOW.minus(Duration.ofDays(1))));
    }

    @Test void metadata() {
        assertEquals("new-merchant-high-value", rule.id().value());
        assertEquals(1, rule.version());
    }

    @Test void firesForNewMerchantAtFloor() {
        var out = rule.evaluate(ctx(subject("5000", "ZAR", "MER-NEW", "5812", "ZA"), params(), historyWith("MER-OLD")));
        var fired = assertInstanceOf(RuleOutcome.Fired.class, out);
        assertEquals(Severity.MEDIUM, fired.severity());
        assertEquals(20, fired.score());
        assertEquals("MER-NEW", fired.evidence().get("merchant_id"));
        assertEquals("5000.0000", fired.evidence().get("min_amount"));
    }

    @Test void firesAboveFloor() {
        var out = rule.evaluate(ctx(subject("5000.0001", "ZAR", "MER-NEW", "5812", "ZA"), params(), historyWith("MER-OLD")));
        assertInstanceOf(RuleOutcome.Fired.class, out);
    }

    @Test void doesNotFireJustBelowFloor() {
        var out = rule.evaluate(ctx(subject("4999.9999", "ZAR", "MER-NEW", "5812", "ZA"), params(), historyWith("MER-OLD")));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void doesNotFireForKnownMerchant() {
        var out = rule.evaluate(ctx(subject("99999", "ZAR", "MER-OLD", "5812", "ZA"), params(), historyWith("MER-OLD")));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void emptyHistoryNotFired() {
        var out = rule.evaluate(ctx(subject("99999", "ZAR", "MER-NEW", "5812", "ZA"), params(), StubCustomerHistory.empty(NOW)));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void malformedParamsThrow() {
        assertThrows(RuntimeException.class, () -> rule.evaluate(ctx(subject("99999", "ZAR", "MER-NEW", "5812", "ZA"),
                StubRuleParameters.of("currency", "ZAR"), historyWith("MER-OLD"))));
        assertThrows(RuntimeException.class, () -> rule.evaluate(ctx(subject("99999", "ZAR", "MER-NEW", "5812", "ZA"),
                StubRuleParameters.of("minAmount", 5000), historyWith("MER-OLD"))));
    }
}
