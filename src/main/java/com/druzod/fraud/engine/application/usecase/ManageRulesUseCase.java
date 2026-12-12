package com.druzod.fraud.engine.application.usecase;

import com.druzod.fraud.engine.domain.port.RuleHitStats;
import com.druzod.fraud.engine.domain.rule.RuleDefinition;
import com.druzod.fraud.engine.domain.rule.RuleId;
import com.druzod.fraud.engine.domain.rule.RuleMode;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface ManageRulesUseCase {
    List<RuleDefinition> list();

    Optional<RuleDefinition> get(RuleId ruleId);

    /** Persists via RuleDefinitionPort, then reloads the registry so the change takes effect with no restart. */
    RuleDefinition update(RuleId ruleId, boolean enabled, RuleMode mode, Map<String, Object> params, String actor);

    Map<RuleId, RuleHitStats> hitStats(Duration window);
}
