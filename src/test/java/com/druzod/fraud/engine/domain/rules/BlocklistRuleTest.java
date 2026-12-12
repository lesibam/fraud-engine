package com.druzod.fraud.engine.domain.rules;

import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.druzod.fraud.engine.domain.rules.RuleTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

class BlocklistRuleTest {

    private final BlocklistRule rule = new BlocklistRule();

    private StubRuleParameters params() {
        return StubRuleParameters.of(
                "merchants", List.of("MER-BAD"),
                "countries", List.of("KP", "IR"),
                "mccs", List.of("7995"));
    }

    @Test void metadata() {
        assertEquals("blocklist", rule.id().value());
        assertEquals(1, rule.version());
        assertTrue(rule.requiredSignals().isEmpty());
    }

    @Test void firesOnBlocklistedMerchant() {
        var out = rule.evaluate(ctx(subject("10", "ZAR", "MER-BAD", "5812", "ZA"), params(), StubCustomerHistory.empty(NOW)));
        var fired = assertInstanceOf(RuleOutcome.Fired.class, out);
        assertEquals(Severity.CRITICAL, fired.severity());
        assertEquals(60, fired.score());
        assertEquals("merchant", fired.evidence().get("matched_on"));
        assertEquals("MER-BAD", fired.evidence().get("matched"));
    }

    @Test void firesOnBlocklistedCountry() {
        var out = rule.evaluate(ctx(subject("10", "ZAR", "MER-OK", "5812", "KP"), params(), StubCustomerHistory.empty(NOW)));
        var fired = assertInstanceOf(RuleOutcome.Fired.class, out);
        assertEquals("country", fired.evidence().get("matched_on"));
        assertEquals("KP", fired.evidence().get("matched"));
        assertEquals("KP", fired.evidence().get("country"));
    }

    @Test void firesOnBlocklistedMcc() {
        var out = rule.evaluate(ctx(subject("10", "ZAR", "MER-OK", "7995", "ZA"), params(), StubCustomerHistory.empty(NOW)));
        var fired = assertInstanceOf(RuleOutcome.Fired.class, out);
        assertEquals("mcc", fired.evidence().get("matched_on"));
        assertEquals("7995", fired.evidence().get("matched"));
        assertEquals("7995", fired.evidence().get("merchant_category_code"));
    }

    @Test void doesNotFireWhenNothingMatches() {
        var out = rule.evaluate(ctx(subject("10", "ZAR", "MER-OK", "5812", "ZA"), params(), StubCustomerHistory.empty(NOW)));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void emptyBlocklistsDoNotFire() {
        var p = StubRuleParameters.of("merchants", List.of(), "countries", List.of(), "mccs", List.of());
        var out = rule.evaluate(ctx(subject("10", "ZAR", "MER-BAD", "7995", "KP"), p, StubCustomerHistory.empty(NOW)));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void malformedParamsThrow() {
        assertThrows(RuntimeException.class, () -> rule.evaluate(ctx(subject("10", "ZAR"),
                StubRuleParameters.of("countries", List.of("KP"), "mccs", List.of("7995")), StubCustomerHistory.empty(NOW))));
        assertThrows(RuntimeException.class, () -> rule.evaluate(ctx(subject("10", "ZAR"),
                StubRuleParameters.of("merchants", List.of(), "mccs", List.of("7995")), StubCustomerHistory.empty(NOW))));
        assertThrows(RuntimeException.class, () -> rule.evaluate(ctx(subject("10", "ZAR"),
                StubRuleParameters.of("merchants", List.of(), "countries", List.of()), StubCustomerHistory.empty(NOW))));
    }
}
