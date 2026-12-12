package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.model.RulesetVersion;
import com.druzod.fraud.engine.domain.port.RuleDefinitionPort;
import com.druzod.fraud.engine.domain.rule.FraudRule;
import com.druzod.fraud.engine.domain.rule.RuleDefinition;
import com.druzod.fraud.engine.domain.rule.RuleId;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable snapshot in a single volatile field; {@link #reload()} builds a fresh snapshot and
 * swaps the reference — readers never lock and an in-flight evaluation sees one coherent ruleset (§7).
 * Database is the source of truth: a bean with no definition is disabled; a definition with no
 * matching bean is skipped (config layer logs this — application does no framework logging).
 */
public final class RuleRegistryImpl implements RuleRegistry {

    private final RuleDefinitionPort definitionsPort;
    private final Map<RuleId, FraudRule> beansById;
    private final EvaluationMetricsPort metrics;

    private volatile Snapshot snapshot;
    private volatile List<RuleId> definitionsWithoutBeans = List.of();
    private volatile List<RuleId> beansWithoutDefinitions = List.of();

    public RuleRegistryImpl(RuleDefinitionPort definitionsPort, List<FraudRule> ruleBeans,
                            EvaluationMetricsPort metrics) {
        this.definitionsPort = Objects.requireNonNull(definitionsPort, "definitionsPort");
        this.metrics = metrics == null ? EvaluationMetricsPort.noop() : metrics;
        Map<RuleId, FraudRule> byId = new LinkedHashMap<>();
        for (FraudRule bean : ruleBeans) {
            byId.put(bean.id(), bean);
        }
        this.beansById = Map.copyOf(byId);
        this.snapshot = new Snapshot(Map.of(), List.of(), RulesetVersion.from(List.of()));
    }

    @Override
    public Snapshot snapshot() {
        return snapshot;
    }

    @Override
    public java.util.List<com.druzod.fraud.engine.domain.rule.RuleId> definitionsWithoutBeans() {
        return definitionsWithoutBeans;
    }

    @Override
    public java.util.List<com.druzod.fraud.engine.domain.rule.RuleId> beansWithoutDefinitions() {
        return beansWithoutDefinitions;
    }

    @Override
    public synchronized void reload() {
        List<RuleDefinition> all = definitionsPort.loadAll();
        List<RuleDefinition> kept = new ArrayList<>();
        Map<RuleId, FraudRule> enabled = new LinkedHashMap<>();
        for (RuleDefinition definition : all) {
            FraudRule bean = beansById.get(definition.ruleId());
            if (bean == null) {
                continue; // definition without bean: skipped (missing rule deployment)
            }
            kept.add(definition);
            if (definition.enabled()) {
                enabled.put(definition.ruleId(), bean);
            }
        }
        // Beans with no definition are disabled by default (not in snapshot maps).
        this.definitionsWithoutBeans = all.stream()
                .map(RuleDefinition::ruleId)
                .filter(id -> !beansById.containsKey(id))
                .sorted(java.util.Comparator.comparing(RuleId::value))
                .toList();
        var definedIds = new java.util.HashSet<RuleId>();
        all.forEach(d -> definedIds.add(d.ruleId()));
        this.beansWithoutDefinitions = beansById.keySet().stream()
                .filter(id -> !definedIds.contains(id))
                .sorted(java.util.Comparator.comparing(RuleId::value))
                .toList();
        var version = RulesetVersion.from(kept.stream().filter(RuleDefinition::enabled).toList());
        this.snapshot = new Snapshot(enabled, kept, version);
        metrics.rulesetVersion(version.value());
    }
}
