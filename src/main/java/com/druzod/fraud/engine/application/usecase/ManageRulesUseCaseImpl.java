package com.druzod.fraud.engine.application.usecase;

import com.druzod.fraud.engine.application.engine.RuleRegistry;
import com.druzod.fraud.engine.domain.port.EvaluationRepositoryPort;
import com.druzod.fraud.engine.domain.port.RuleDefinitionPort;
import com.druzod.fraud.engine.domain.port.RuleHitStats;
import com.druzod.fraud.engine.domain.rule.RuleDefinition;
import com.druzod.fraud.engine.domain.rule.RuleId;
import com.druzod.fraud.engine.domain.rule.RuleMode;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public final class ManageRulesUseCaseImpl implements ManageRulesUseCase {

    private final RuleDefinitionPort ruleDefinitions;
    private final EvaluationRepositoryPort evaluations;
    private final RuleRegistry registry;

    public ManageRulesUseCaseImpl(RuleDefinitionPort ruleDefinitions,
                                  EvaluationRepositoryPort evaluations,
                                  RuleRegistry registry) {
        this.ruleDefinitions = Objects.requireNonNull(ruleDefinitions, "ruleDefinitions");
        this.evaluations = Objects.requireNonNull(evaluations, "evaluations");
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    @Override
    public List<RuleDefinition> list() {
        return ruleDefinitions.loadAll();
    }

    @Override
    public Optional<RuleDefinition> get(RuleId ruleId) {
        return ruleDefinitions.loadAll().stream()
                .filter(d -> d.ruleId().equals(ruleId))
                .findFirst();
    }

    @Override
    public RuleDefinition update(RuleId ruleId, boolean enabled, RuleMode mode,
                                 Map<String, Object> params, String actor) {
        var updated = ruleDefinitions.update(ruleId, enabled, mode, params, actor);
        registry.reload(); // takes effect with no restart, atomically for in-flight evaluations
        return updated;
    }

    @Override
    public Map<RuleId, RuleHitStats> hitStats(Duration window) {
        return evaluations.hitStats(window == null ? Duration.ofDays(30) : window);
    }
}
