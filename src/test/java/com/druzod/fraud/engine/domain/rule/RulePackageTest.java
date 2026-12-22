package com.druzod.fraud.engine.domain.rule;

import com.druzod.fraud.engine.application.engine.MapRuleParameters;
import com.druzod.fraud.engine.domain.model.Severity;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class RulePackageTest {

    @Test
    void ruleIdValidatesLowerKebabCase() {
        // Valid
        assertEquals("amount-threshold", new RuleId("amount-threshold").value());
        assertEquals("a", new RuleId("a").value());
        assertEquals("a-b-c", new RuleId("a-b-c").value());
        assertEquals("rule123", new RuleId("rule123").value());

        // Invalid - uppercase
        assertThrows(IllegalArgumentException.class, () -> new RuleId("Amount-threshold"));
        // Invalid - underscore
        assertThrows(IllegalArgumentException.class, () -> new RuleId("amount_threshold"));
        // Invalid - starts with hyphen
        assertThrows(IllegalArgumentException.class, () -> new RuleId("-amount"));
        // Invalid - ends with hyphen
        assertThrows(IllegalArgumentException.class, () -> new RuleId("amount-"));
        // Invalid - double hyphen
        assertThrows(IllegalArgumentException.class, () -> new RuleId("amount--threshold"));
        // Null
        assertThrows(NullPointerException.class, () -> new RuleId(null));
    }

    @Test
    void mapRuleParametersBasic() {
        var params = new MapRuleParameters(Map.<String, Object>of(
                "decimal", new BigDecimal("10.5"),
                "int", 42,
                "duration", Duration.ofMinutes(10),
                "string", "hello",
                "bool", true,
                "set", Set.of("a", "b"),
                "nested", Map.<String, Object>of("key", "value")
        ));

        assertEquals(new BigDecimal("10.5"), params.decimal("decimal"));
        assertEquals(42, params.integer("int"));
        assertEquals(Duration.ofMinutes(10), params.duration("duration"));
        assertEquals("hello", params.string("string"));
        assertTrue(params.bool("bool"));
        assertEquals(Set.of("a", "b"), params.stringSet("set"));
        assertEquals(Map.<String, Object>of("key", "value"), params.orElse("nested", Map.of()));
    }

    @Test
    void mapRuleParametersNumberConversions() {
        var params = new MapRuleParameters(Map.<String, Object>of(
                "long", 100L,
                "double", 3.14,
                "bigDecimal", new BigDecimal("99.99"),
                "intString", "123",
                "decimalString", "45.67"
        ));

        assertEquals(new BigDecimal("100"), params.decimal("long"));
        assertEquals(new BigDecimal("3.14"), params.decimal("double"));
        assertEquals(new BigDecimal("99.99"), params.decimal("bigDecimal"));
        assertEquals(123, params.integer("intString"));
        assertEquals(new BigDecimal("45.67"), params.decimal("decimalString"));
    }

    @Test
    void mapRuleParametersMissingKeyThrows() {
        var params = new MapRuleParameters(Map.<String, Object>of("a", "1"));
        assertThrows(RuleEvaluationException.class, () -> params.decimal("missing"));
        assertThrows(RuleEvaluationException.class, () -> params.integer("missing"));
        assertThrows(RuleEvaluationException.class, () -> params.duration("missing"));
        assertThrows(RuleEvaluationException.class, () -> params.string("missing"));
        assertThrows(RuleEvaluationException.class, () -> params.bool("missing"));
        assertThrows(RuleEvaluationException.class, () -> params.stringSet("missing"));
    }

    @Test
    void mapRuleParametersMistypedKeyThrows() {
        var params = new MapRuleParameters(Map.<String, Object>of("notDecimal", "not-a-number"));
        assertThrows(RuleEvaluationException.class, () -> params.decimal("notDecimal"));
        assertThrows(RuleEvaluationException.class, () -> params.integer("notDecimal"));
        assertThrows(RuleEvaluationException.class, () -> params.duration("notDecimal"));
    }

    @Test
    void mapRuleParametersOrElseReturnsFallback() {
        var params = new MapRuleParameters(Map.<String, Object>of("a", "1"));
        assertEquals("fallback", params.orElse("missing", "fallback"));
        assertEquals("1", params.orElse("a", "fallback"));
    }

    @Test
    void ruleOutcomeFiredValidates() {
        var ruleId = new RuleId("test-rule");
        var evidence = Map.<String, Object>of("amount", "100", "currency", "ZAR");

        // Valid
        var fired = new RuleOutcome.Fired(ruleId, 1, Severity.HIGH, 35, "reason", evidence);
        assertEquals(ruleId, fired.ruleId());
        assertEquals(1, fired.ruleVersion());
        assertEquals(Severity.HIGH, fired.severity());
        assertEquals(35, fired.score());
        assertEquals("reason", fired.reason());
        assertEquals(evidence, fired.evidence());

        // Score bounds
        assertThrows(IllegalArgumentException.class, () -> new RuleOutcome.Fired(
                ruleId, 1, Severity.HIGH, -1, "reason", evidence));
        assertThrows(IllegalArgumentException.class, () -> new RuleOutcome.Fired(
                ruleId, 1, Severity.HIGH, 101, "reason", evidence));

        // Null checks
        assertThrows(NullPointerException.class, () -> new RuleOutcome.Fired(
                null, 1, Severity.HIGH, 35, "reason", evidence));
        assertThrows(NullPointerException.class, () -> new RuleOutcome.Fired(
                ruleId, 1, null, 35, "reason", evidence));
        assertThrows(NullPointerException.class, () -> new RuleOutcome.Fired(
                ruleId, 1, Severity.HIGH, 35, null, evidence));
        assertThrows(NullPointerException.class, () -> new RuleOutcome.Fired(
                ruleId, 1, Severity.HIGH, 35, "reason", null));
    }

    @Test
    void ruleOutcomeNotFiredValidates() {
        var ruleId = new RuleId("test-rule");
        var notFired = new RuleOutcome.NotFired(ruleId, 1);
        assertEquals(ruleId, notFired.ruleId());
        assertEquals(1, notFired.ruleVersion());

        assertThrows(NullPointerException.class, () -> new RuleOutcome.NotFired(null, 1));
    }

    @Test
    void ruleOutcomeErroredValidates() {
        var ruleId = new RuleId("test-rule");
        var errored = new RuleOutcome.Errored(ruleId, 1, "error message");
        assertEquals(ruleId, errored.ruleId());
        assertEquals(1, errored.ruleVersion());
        assertEquals("error message", errored.message());

        assertThrows(NullPointerException.class, () -> new RuleOutcome.Errored(null, 1, "msg"));
        assertThrows(NullPointerException.class, () -> new RuleOutcome.Errored(ruleId, 1, null));
    }
}
