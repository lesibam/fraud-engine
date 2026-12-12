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
}
