package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.rule.Signal;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Declarative (YAML-authored) rule specification: a condition tree over named facts
 * computed from the transaction + customer-history snapshot. Parsed from plain maps
 * (SnakeYAML in the config layer) so this type stays framework-free.
 *
 * <p>Node shapes: {@code {all: [node...]}}, {@code {any: [node...]}}, or a leaf
 * {@code {fact, op, value|values|param, window?, currency?, ...options}}.
 * A leaf may reference a rule parameter with {@code param: <key>} instead of a literal
 * {@code value}/{@code values}; parameters then come from the rule_definition params
 * (admin-editable without redeploy), falling back to the YAML literal.</p>
 */
public record DeclarativeRuleSpec(
        String id,
        int version,
        Severity severity,
        int score,
        String message,
        Set<Signal> signals,
        ConditionNode condition
) {
    public DeclarativeRuleSpec {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(signals, "signals");
        Objects.requireNonNull(condition, "condition");
        if (score < 0 || score > 100) {
            throw new IllegalArgumentException("score must be 0..100 for rule '" + id + "'");
        }
    }

    /** Condition tree node. */
    public sealed interface ConditionNode permits All, Any, Leaf {
    }

    public record All(List<ConditionNode> children) implements ConditionNode {
        public All {
            children = List.copyOf(children);
        }
    }

    public record Any(List<ConditionNode> children) implements ConditionNode {
        public Any {
            children = List.copyOf(children);
        }
    }

    /**
     * Leaf comparison. {@code value} is the raw YAML scalar (Number/String/Boolean);
     * {@code values} is used by IN/NOT_IN/BETWEEN; {@code param} names a rule parameter
     * overriding {@code value}/{@code values} when present in rule_definition params.
     * {@code options} carries fact-specific extras (e.g. structuring threshold/bandPercent).
     */
    public record Leaf(
            String fact,
            String op,
            Object value,
            List<String> values,
            Duration window,
            String currency,
            String param,
            Map<String, Object> options
    ) implements ConditionNode {
        public Leaf {
            Objects.requireNonNull(fact, "fact");
            Objects.requireNonNull(op, "op");
            values = values == null ? List.of() : List.copyOf(values);
            options = options == null ? Map.of() : Map.copyOf(options);
        }
    }

    /** Facts a leaf may reference (see DeclarativeRule for computation semantics). */
    public static final Set<String> KNOWN_FACTS = Set.of(
            "amount", "currency", "country", "previousCountry", "merchantId",
            "merchantCategoryCode", "channel", "category", "customerId",
            "hourUtc", "merchantKnown", "hasHistory", "recentCount", "historyCount",
            "recentSum", "amountVsMedian", "minutesSincePrevious", "countryChangedWithin",
            "habitualHour", "distinctCountries", "structuringCount", "amountModulo",
            "channelChanged", "duplicateAmountMerchantCount",
            // Phase B1 auth facts
            "failedAttemptCount", "authEventWithin", "minutesSinceAuthEvent",
            // Phase B2/C cross-customer + profile facts
            "merchantRecentCount", "merchantRecentSum", "sharedDeviceCustomerCount",
            "countryShare", "merchantConcentration");

    /** Facts that are meaningless without a window (validation requires one). */
    private static final Set<String> WINDOWED_FACTS = Set.of(
            "recentCount", "historyCount", "recentSum", "distinctCountries", "countryChangedWithin",
            "duplicateAmountMerchantCount",
            // Phase B/C windowed facts
            "failedAttemptCount", "authEventWithin",
            "merchantRecentCount", "merchantRecentSum", "sharedDeviceCustomerCount",
            "merchantConcentration");

    /** Parses one rule map (as loaded from YAML) into a validated spec. */
    public static DeclarativeRuleSpec fromMap(Map<String, Object> map) {
        Objects.requireNonNull(map, "rule map");
        var id = requiredString(map, "id");
        var version = map.get("version") instanceof Number n ? n.intValue() : 1;
        Severity severity;
        try {
            severity = Severity.valueOf(requiredString(map, "severity").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("rule '" + id + "': invalid severity '" + map.get("severity") + "'", e);
        }
        var score = map.get("score") instanceof Number n ? n.intValue() : 0;
        var message = requiredString(map, "message");
        var signals = new java.util.LinkedHashSet<Signal>();
        if (map.get("signals") instanceof List<?> list) {
            for (Object item : list) {
                try {
                    signals.add(Signal.valueOf(String.valueOf(item).toUpperCase(Locale.ROOT)));
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException("rule '" + id + "': unknown signal '" + item + "'", e);
                }
            }
        }
        Object conditionRaw = map.get("all") != null ? Map.of("all", map.get("all"))
                : map.get("any") != null ? Map.of("any", map.get("any"))
                : map.get("condition");
        if (conditionRaw == null) {
            throw new IllegalArgumentException("rule '" + id + "': missing condition (all/any/condition)");
        }
        return new DeclarativeRuleSpec(id, version, severity, score, message,
                Set.copyOf(signals), parseNode(conditionRaw, id));
    }

    static ConditionNode parseNode(Object raw, String ruleId) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("rule '" + ruleId + "': condition node must be a mapping, got " + raw);
        }
        @SuppressWarnings("unchecked")
        var m = (Map<String, Object>) map;
        if (m.containsKey("all")) {
            return new All(parseChildren(m.get("all"), ruleId));
        }
        if (m.containsKey("any")) {
            return new Any(parseChildren(m.get("any"), ruleId));
        }
        var fact = requiredString(m, "fact");
        if (!KNOWN_FACTS.contains(fact)) {
            throw new IllegalArgumentException("rule '" + ruleId + "': unknown fact '" + fact
                    + "' (known: " + KNOWN_FACTS + ")");
        }
        // canonical op form: upper-case, underscores removed (accepts isTrue / IS_TRUE / is_true)
        var op = requiredString(m, "op").toUpperCase(Locale.ROOT).replace("_", "");
        if (!Set.of("EQ", "NE", "GT", "GTE", "LT", "LTE", "IN", "NOTIN", "BETWEEN", "ISTRUE", "ISFALSE").contains(op)) {
            throw new IllegalArgumentException("rule '" + ruleId + "': unknown op '" + op + "'");
        }
        Duration window = null;
        if (m.get("window") != null) {
            try {
                window = Duration.parse(String.valueOf(m.get("window")));
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("rule '" + ruleId + "': invalid window '" + m.get("window") + "'", e);
            }
        }
        if (WINDOWED_FACTS.contains(fact) && window == null) {
            throw new IllegalArgumentException("rule '" + ruleId + "': fact '" + fact + "' requires a window (ISO-8601 duration)");
        }
        List<String> values = new ArrayList<>();
        if (m.get("values") instanceof List<?> list) {
            for (Object o : list) {
                values.add(String.valueOf(o));
            }
        }
        var options = new LinkedHashMap<String, Object>();
        for (String key : List.of("threshold", "bandPercent", "modulo", "withinMinutes", "type")) {
            if (m.get(key) != null) {
                options.put(key, m.get(key));
            }
        }
        return new Leaf(fact, op, m.get("value"), values, window,
                m.get("currency") == null ? null : String.valueOf(m.get("currency")),
                m.get("param") == null ? null : String.valueOf(m.get("param")),
                options);
    }

    private static List<ConditionNode> parseChildren(Object raw, String ruleId) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            throw new IllegalArgumentException("rule '" + ruleId + "': all/any requires a non-empty list");
        }
        var out = new ArrayList<ConditionNode>();
        for (Object item : list) {
            out.add(parseNode(item, ruleId));
        }
        return out;
    }

    private static String requiredString(Map<String, Object> map, String key) {
        var v = map.get(key);
        if (v == null || String.valueOf(v).isBlank()) {
            throw new IllegalArgumentException("missing required key '" + key + "' in rule map " + map.keySet());
        }
        return String.valueOf(v);
    }
}
