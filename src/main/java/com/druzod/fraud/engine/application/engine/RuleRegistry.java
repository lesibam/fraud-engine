package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.model.RulesetVersion;
import com.druzod.fraud.engine.domain.rule.FraudRule;
import com.druzod.fraud.engine.domain.rule.RuleDefinition;
import com.druzod.fraud.engine.domain.rule.RuleId;

import java.util.List;
import java.util.Map;

/**
 * Holds enabled rules + definitions + ruleset version as one immutable snapshot in a
 * single volatile field; reload() swaps the reference atomically (readers never lock).
 */
public interface RuleRegistry {

    record Snapshot(
            Map<RuleId, FraudRule> rulesById,
            List<RuleDefinition> definitions,
            RulesetVersion rulesetVersion
    ) {
        public Snapshot {
            rulesById = Map.copyOf(rulesById);
            definitions = List.copyOf(definitions);
        }

        public List<RuleDefinition> enabledDefinitions() {
            return definitions.stream().filter(RuleDefinition::enabled).toList();
        }
    }

    Snapshot snapshot();

    /** Rebuild snapshot from RuleDefinitionPort + discovered FraudRule beans and swap atomically. */
    void reload();

    /**
     * Rule ids with a persisted definition but no matching FraudRule bean as of the last
     * reload — skipped during evaluation (a deployment gap worth warning about).
     * Default empty for test doubles.
     */
    default List<RuleId> definitionsWithoutBeans() {
        return List.of();
    }

    /**
     * Bean ids with no persisted definition as of the last reload — disabled by default
     * (the database is the source of truth, so a newly deployed rule cannot fire early).
     * Default empty for test doubles.
     */
    default List<RuleId> beansWithoutDefinitions() {
        return List.of();
    }
}
