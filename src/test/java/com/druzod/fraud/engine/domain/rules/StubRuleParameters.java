package com.druzod.fraud.engine.domain.rules;

import com.druzod.fraud.engine.domain.rule.RuleEvaluationException;
import com.druzod.fraud.engine.domain.rule.RuleParameters;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Test stub matching the documented Phase-3 semantics:
 * {@code orElse} returns the raw stored value (cast) or the fallback when absent;
 * typed getters throw {@link RuleEvaluationException} on missing/mistyped keys.
 */
final class StubRuleParameters implements RuleParameters {

    private final Map<String, Object> values;

    StubRuleParameters(Map<String, Object> values) {
        this.values = new LinkedHashMap<>(values);
    }

    static StubRuleParameters of(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put((String) keyValues[i], keyValues[i + 1]);
        }
        return new StubRuleParameters(map);
    }

    private Object require(String key) {
        if (!values.containsKey(key) || values.get(key) == null) {
            throw new RuleEvaluationException("missing parameter: " + key);
        }
        return values.get(key);
    }

    @Override public BigDecimal decimal(String key) {
        Object v = require(key);
        if (v instanceof BigDecimal bd) return bd;
        if (v instanceof Number n) return new BigDecimal(n.toString());
        if (v instanceof String s) {
            try { return new BigDecimal(s); }
            catch (NumberFormatException e) { throw new RuleEvaluationException("mistyped decimal: " + key, e); }
        }
        throw new RuleEvaluationException("mistyped decimal: " + key);
    }

    @Override public int integer(String key) {
        Object v = require(key);
        if (v instanceof Number n) return n.intValue();
        if (v instanceof String s) {
            try { return Integer.parseInt(s); }
            catch (NumberFormatException e) { throw new RuleEvaluationException("mistyped integer: " + key, e); }
        }
        throw new RuleEvaluationException("mistyped integer: " + key);
    }

    @Override public Duration duration(String key) {
        Object v = require(key);
        if (v instanceof Duration d) return d;
        if (v instanceof String s) {
            try { return Duration.parse(s); }
            catch (RuntimeException e) { throw new RuleEvaluationException("mistyped duration: " + key, e); }
        }
        throw new RuleEvaluationException("mistyped duration: " + key);
    }

    @Override public String string(String key) {
        Object v = require(key);
        if (v instanceof String s) return s;
        throw new RuleEvaluationException("mistyped string: " + key);
    }

    @Override public Set<String> stringSet(String key) {
        Object v = require(key);
        if (v instanceof Collection<?> c) {
            return c.stream().map(String::valueOf).collect(Collectors.toSet());
        }
        throw new RuleEvaluationException("mistyped stringSet: " + key);
    }

    @Override public boolean bool(String key) {
        Object v = require(key);
        if (v instanceof Boolean b) return b;
        throw new RuleEvaluationException("mistyped bool: " + key);
    }

    @SuppressWarnings("unchecked")
    @Override public <T> T orElse(String key, T fallback) {
        if (!values.containsKey(key)) return fallback;
        Object v = values.get(key);
        return v == null ? fallback : (T) v;
    }
}
