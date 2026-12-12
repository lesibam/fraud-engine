package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.model.Decision;
import com.druzod.fraud.engine.domain.model.Evaluation;
import com.druzod.fraud.engine.domain.model.EvaluationId;
import com.druzod.fraud.engine.domain.model.FraudFlag;
import com.druzod.fraud.engine.domain.model.Transaction;
import com.druzod.fraud.engine.domain.rule.RuleContext;
import com.druzod.fraud.engine.domain.rule.RuleId;
import com.druzod.fraud.engine.domain.rule.RuleMode;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;
import com.druzod.fraud.engine.domain.rule.Signal;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * {@link RuleEngine} per §7, in order. Catches {@code RuntimeException} only — never {@code Throwable} (D3).
 * Performs NO persistence; {@code EvaluateTransactionUseCase} owns that.
 * Time comes from the injected {@link Clock} (infrastructure), so this class contains no {@code Instant.now}.
 */
public final class RuleEngineImpl implements RuleEngine {

    private final RuleRegistry registry;
    private final HistoryLoader historyLoader;
    private final ScoreAggregator scoreAggregator;
    private final DecisionPolicy decisionPolicy;
    private final EvaluationMetricsPort metrics;
    private final Clock clock;
    private final IdGenerator idGenerator;

    public RuleEngineImpl(RuleRegistry registry, HistoryLoader historyLoader,
                          ScoreAggregator scoreAggregator, DecisionPolicy decisionPolicy,
                          EvaluationMetricsPort metrics, Clock clock, IdGenerator idGenerator) {
        this.registry = registry;
        this.historyLoader = historyLoader;
        this.scoreAggregator = scoreAggregator;
        this.decisionPolicy = decisionPolicy;
        this.metrics = metrics == null ? EvaluationMetricsPort.noop() : metrics;
        this.clock = clock;
        this.idGenerator = idGenerator;
    }

    @Override
    public Evaluation evaluate(Transaction transaction) {
        long startedMillis = clock.millis();
        RuleRegistry.Snapshot snapshot = registry.snapshot();
        var enabledDefinitions = snapshot.enabledDefinitions().stream()
                .sorted(Comparator.comparing(d -> d.ruleId().value()))
                .toList();

        Set<Signal> signals = new HashSet<>();
        for (var definition : enabledDefinitions) {
            var rule = snapshot.rulesById().get(definition.ruleId());
            if (rule != null) {
                signals.addAll(rule.requiredSignals());
            }
        }

        var history = historyLoader.load(
                transaction.customerId(), transaction.occurredAt(), signals,
                transaction.id(), transaction.amount().currency());

        List<RuleOutcome> outcomes = new ArrayList<>();
        List<FraudFlag> flags = new ArrayList<>();
        List<RuleOutcome.Errored> errors = new ArrayList<>();
        Set<RuleId> activeIds = new HashSet<>();

        for (var definition : enabledDefinitions) {
            var rule = snapshot.rulesById().get(definition.ruleId());
            if (rule == null) {
                continue;
            }
            if (definition.mode() == RuleMode.ACTIVE) {
                activeIds.add(definition.ruleId());
            }
            RuleOutcome outcome;
            try {
                var context = new RuleContext(transaction, new MapRuleParameters(definition.params()), history);
                outcome = rule.evaluate(context);
                if (outcome == null) {
                    outcome = new RuleOutcome.Errored(definition.ruleId(), definition.version(),
                            "rule returned null outcome");
                }
            } catch (RuntimeException e) {
                String message = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                outcome = new RuleOutcome.Errored(definition.ruleId(), definition.version(), message);
            }
            outcomes.add(outcome);
            switch (outcome) {
                case RuleOutcome.Fired fired -> {
                    metrics.ruleOutcome(fired.ruleId(), "fired", definition.mode());
                    flags.add(new FraudFlag(fired.ruleId(), fired.ruleVersion(), fired.severity(),
                            fired.score(), fired.reason(), fired.evidence(),
                            definition.mode() == RuleMode.SHADOW));
                }
                case RuleOutcome.NotFired notFired -> metrics.ruleOutcome(notFired.ruleId(), "not_fired", definition.mode());
                case RuleOutcome.Errored errored -> {
                    metrics.ruleOutcome(errored.ruleId(), "errored", definition.mode());
                    errors.add(errored);
                }
            }
        }

        int totalScore = scoreAggregator.totalScore(outcomes, activeIds);
        Decision decision = decisionPolicy.decide(totalScore, errors);
        long durationMillis = Math.max(0, clock.millis() - startedMillis);
        metrics.evaluationDuration(decision, durationMillis);
        metrics.decision(decision);

        return new Evaluation(
                new EvaluationId(idGenerator.newId()),
                transaction.id(),
                transaction.customerId(),
                snapshot.rulesetVersion(),
                decision,
                totalScore,
                flags,
                errors,
                clock.instant(),
                durationMillis);
    }
}
