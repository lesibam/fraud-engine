package com.druzod.fraud.engine.domain.port;

import com.druzod.fraud.engine.domain.rule.RuleDefinition;
import com.druzod.fraud.engine.domain.rule.RuleId;
import com.druzod.fraud.engine.domain.rule.RuleMode;

import java.util.List;
import java.util.Map;

/** Persistence port for rule administration. Updates must also write rule_definition_audit. */
public interface RuleDefinitionPort {
    List<RuleDefinition> loadAll();

    RuleDefinition update(RuleId ruleId, boolean enabled, RuleMode mode, Map<String, Object> params, String actor);
}
