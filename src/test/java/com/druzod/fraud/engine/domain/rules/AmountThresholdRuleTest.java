package com.druzod.fraud.engine.domain.rules;

import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static com.druzod.fraud.engine.domain.rules.RuleTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

class AmountThresholdRuleTest {

    private final AmountThresholdRule rule = new AmountThresholdRule();

    private StubRuleParameters params() {
        return StubRuleParameters.of(
                "thresholds", Map.of("ZAR", 25000, "USD", new BigDecimal("1500"), "EUR", "1400"),
                "default", 1500);
    }

    @Test void metadata() {
        assertEquals("amount-threshold", rule.id().value());
        assertEquals(1, rule.version());
        assertTrue(rule.requiredSignals().isEmpty());
    }

    @Test void firesAboveZarThreshold() {
        var out = rule.evaluate(ctx(subject("25000.0001", "ZAR"), params(), StubCustomerHistory.empty(NOW)));
        var fired = assertInstanceOf(RuleOutcome.Fired.class, out);
        assertEquals(Severity.HIGH, fired.severity());
        assertEquals(35, fired.score());
        assertEquals("25000.0001", fired.evidence().get("amount"));
        assertEquals("25000", fired.evidence().get("threshold"));
        assertEquals("ZAR", fired.evidence().get("currency"));
    }

    @Test void doesNotFireAtExactThreshold() {
        var out = rule.evaluate(ctx(subject("25000", "ZAR"), params(), StubCustomerHistory.empty(NOW)));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void doesNotFireBelowThreshold() {
        var out = rule.evaluate(ctx(subject("100", "ZAR"), params(), StubCustomerHistory.empty(NOW)));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void usesUsdThresholdFromNestedMap() {
        var out = rule.evaluate(ctx(subject("1500.0001", "USD"), params(), StubCustomerHistory.empty(NOW)));
        assertInstanceOf(RuleOutcome.Fired.class, out);
    }

    @Test void unknownCurrencyFallsBackToDefault() {
        var out = rule.evaluate(ctx(subject("1500.0001", "GBP"), params(), StubCustomerHistory.empty(NOW)));
        var fired = assertInstanceOf(RuleOutcome.Fired.class, out);
        assertEquals("1500", fired.evidence().get("threshold"));
    }

    @Test void missingThresholdsMapUsesFlatDefault() {
        var p = StubRuleParameters.of("default", 1500);
        var out = rule.evaluate(ctx(subject("1500.0001", "CHF"), p, StubCustomerHistory.empty(NOW)));
        assertInstanceOf(RuleOutcome.Fired.class, out);
    }

    @Test void missingDefaultThrows() {
        var p = StubRuleParameters.of("thresholds", Map.of("ZAR", 25000));
        assertThrows(RuntimeException.class,
                () -> rule.evaluate(ctx(subject("10", "GBP"), p, StubCustomerHistory.empty(NOW))));
    }

    @Test void stringThresholdValueFromNestedMap() {
        var out = rule.evaluate(ctx(subject("1400.0001", "EUR"), params(), StubCustomerHistory.empty(NOW)));
        assertInstanceOf(RuleOutcome.Fired.class, out);
    }

    @Test void unexpectedlyTypedThresholdValueThrows() {
        var p = StubRuleParameters.of("thresholds", Map.of("ZAR", true), "default", 1500);
        assertThrows(RuntimeException.class,
                () -> rule.evaluate(ctx(subject("10", "ZAR"), p, StubCustomerHistory.empty(NOW))));
    }

    @Test void mistypedThresholdValueThrows() {
        var p = StubRuleParameters.of("thresholds", Map.of("ZAR", "not-a-number"), "default", 1500);
        assertThrows(RuntimeException.class,
                () -> rule.evaluate(ctx(subject("10", "ZAR"), p, StubCustomerHistory.empty(NOW))));
    }
}
