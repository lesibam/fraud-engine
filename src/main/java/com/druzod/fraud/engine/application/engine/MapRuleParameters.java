package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.rule.RuleEvaluationException;
import com.druzod.fraud.engine.domain.rule.RuleParameters;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * {@link RuleParameters} over the JSONB params map. Missing/mistyped keys raise
 * {@link RuleEvaluationException} so the engine records the outcome as Errored (D3) — never a silent default.
 * {@code orElse} returns the raw stored value (e.g. a nested Map for {@code thresholds}) when present.
 */
public final class MapRuleParameters implements RuleParameters {

    private final Map<String, Object> params;

    public MapRuleParameters(Map<String, Object> params) {
        this.params = params == null ? Map.of() : Map.copyOf(params);
    }

    private Object required(String key) {
        if (!params.containsKey(key) || params.get(key) == null) {
            throw new RuleEvaluationException("missing rule parameter: " + key);
        }
        return params.get(key);
    }

    @Override
    public BigDecimal decimal(String key) {
        Object v = required(key);
        try {
            if (v instanceof BigDecimal bd) return bd;
            if (v instanceof Number n) return new BigDecimal(n.toString());
            if (v instanceof String s) return new BigDecimal(s);
        } catch (NumberFormatException e) {
            throw new RuleEvaluationException("parameter '" + key + "' is not a decimal: " + v, e);
        }
        throw new RuleEvaluationException("parameter '" + key + "' is not a decimal: " + v);
    }

    @Override
    public int integer(String key) {
        Object v = required(key);
        try {
            if (v instanceof Number n) return n.intValue();
            if (v instanceof String s) return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            throw new RuleEvaluationException("parameter '" + key + "' is not an integer: " + v, e);
        }
        throw new RuleEvaluationException("parameter '" + key + "' is not an integer: " + v);
    }

    @Override
    public Duration duration(String key) {
        Object v = required(key);
        try {
            if (v instanceof Duration d) return d;
            if (v instanceof String s) return Duration.parse(s);
        } catch (RuntimeException e) {
            throw new RuleEvaluationException("parameter '" + key + "' is not an ISO-8601 duration: " + v, e);
        }
        throw new RuleEvaluationException("parameter '" + key + "' is not an ISO-8601 duration: " + v);
    }

    @Override
    public String string(String key) {
        return String.valueOf(required(key));
    }

    @Override
    public Set<String> stringSet(String key) {
        Object v = required(key);
        Set<String> out = new TreeSet<>();
        if (v instanceof Collection<?> c) {
            for (Object o : c) out.add(String.valueOf(o));
            return out;
        }
        if (v instanceof String s) {
            for (String part : s.split(",")) {
                String trimmed = part.trim();
                if (!trimmed.isEmpty()) out.add(trimmed);
            }
            return out;
        }
        throw new RuleEvaluationException("parameter '" + key + "' is not a string set: " + v);
    }

    @Override
    public boolean bool(String key) {
        Object v = required(key);
        if (v instanceof Boolean b) return b;
        if (v instanceof String s) return Boolean.parseBoolean(s);
        throw new RuleEvaluationException("parameter '" + key + "' is not a boolean: " + v);
    }

    @SuppressWarnings("unchecked")
    @Override
    public <T> T orElse(String key, T fallback) {
        if (!params.containsKey(key) || params.get(key) == null) {
            return fallback;
        }
        return (T) params.get(key);
    }
}
