package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.model.AiConfigSnapshot;
import com.druzod.fraud.engine.domain.model.Decision;
import com.druzod.fraud.engine.domain.model.Evaluation;
import com.druzod.fraud.engine.domain.model.EvaluationId;
import com.druzod.fraud.engine.domain.model.FraudFeatureVector;
import com.druzod.fraud.engine.domain.model.FraudFlag;
import com.druzod.fraud.engine.domain.model.MlMode;
import com.druzod.fraud.engine.domain.model.ModelScore;
import com.druzod.fraud.engine.domain.model.Transaction;
import com.druzod.fraud.engine.domain.port.ModelScorerPort;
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
import java.util.Optional;
import java.util.Set;

/**
 * {@link RuleEngine} per §7, in order. Catches {@code RuntimeException} only — never {@code Throwable} (D3).
 * Performs NO persistence; {@code EvaluateTransactionUseCase} owns that (including ML score persistence).
 * Time comes from the injected {@link Clock} (infrastructure), so this class contains no {@code Instant.now}.
 *
 * <p>ML integration: when the AI snapshot says ML is enabled (SHADOW/ACTIVE), history is loaded
 * with all signals, features are extracted after the rules run, and the scorer is invoked once.
 * SHADOW never changes the decision. ACTIVE goes through {@link DecisionAggregator} (rules keep
 * blocking authority). Scorer failure/timeout follows the snapshot's fail-open policy and is
 * recorded as a metric — never propagated, and a missing score is never treated as probability 0.
 * With ML OFF the evaluation is byte-for-byte the pre-AI behaviour.
 */
public final class RuleEngineImpl implements RuleEngine {

    private final RuleRegistry registry;
    private final HistoryLoader historyLoader;
    private final ScoreAggregator scoreAggregator;
    private final DecisionPolicy decisionPolicy;
    private final EvaluationMetricsPort metrics;
    private final Clock clock;
    private final IdGenerator idGenerator;
    private final FeatureExtractor featureExtractor;
    private final ModelScorerPort modelScorer;
    private final AiConfigurationProvider aiProvider;
    private final DecisionAggregator decisionAggregator;

    public RuleEngineImpl(RuleRegistry registry, HistoryLoader historyLoader,
                          ScoreAggregator scoreAggregator, DecisionPolicy decisionPolicy,
                          EvaluationMetricsPort metrics, Clock clock, IdGenerator idGenerator,
                          FeatureExtractor featureExtractor, ModelScorerPort modelScorer,
                          AiConfigurationProvider aiProvider, DecisionAggregator decisionAggregator) {
        this.registry = registry;
        this.historyLoader = historyLoader;
        this.scoreAggregator = scoreAggregator;
        this.decisionPolicy = decisionPolicy;
        this.metrics = metrics == null ? EvaluationMetricsPort.noop() : metrics;
        this.clock = clock;
        this.idGenerator = idGenerator;
        this.featureExtractor = featureExtractor;
        this.modelScorer = modelScorer == null ? (features, version) -> Optional.empty() : modelScorer;
        this.aiProvider = aiProvider == null ? new AiConfigurationProvider() {
            @Override public AiConfigSnapshot snapshot() { return AiConfigSnapshot.off(); }
            @Override public AiConfigSnapshot update(AiConfigSnapshot next, String actor) { return next; }
            @Override public void reload() { }
        } : aiProvider;
        this.decisionAggregator = decisionAggregator;
    }

    @Override
    public Evaluation evaluate(Transaction transaction) {
        return evaluateInternal(transaction, false, AiConfigSnapshot.off()).evaluation();
    }

    @Override
    public EngineResult evaluateWithAi(Transaction transaction) {
        // One consistent AI snapshot for the whole evaluation (guide §3.3).
        return evaluateInternal(transaction, true, aiProvider.snapshot());
    }

    private EngineResult evaluateInternal(Transaction transaction, boolean withAi, AiConfigSnapshot aiSnapshot) {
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
        boolean mlOn = withAi && aiSnapshot.mlEnabled() && aiSnapshot.mlMode() != MlMode.OFF;
        if (mlOn) {
            signals.addAll(Set.of(Signal.RECENT_TRANSACTIONS, Signal.MERCHANT_HISTORY,
                    Signal.BASELINE_STATS, Signal.LAST_LOCATION));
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
        // AUD-02: outcome-aware decide applies mandatory-block rules (e.g. blocklist)
        // before ML combination — DefaultDecisionAggregator never downgrades a BLOCK.
        Decision decision = decisionPolicy.decide(totalScore, errors, outcomes, activeIds);

        Optional<ModelScore> modelScore = Optional.empty();
        Optional<FraudFeatureVector> features = Optional.empty();
        if (mlOn) {
            try {
                var vector = featureExtractor.extract(transaction, history, totalScore, flags.size());
                var scored = modelScorer.score(vector, aiSnapshot.modelVersion());
                if (scored.isPresent()) {
                    modelScore = scored;
                    features = Optional.of(vector);
                    metrics.modelScored(aiSnapshot.mlMode().name());
                    if (aiSnapshot.mlMode() == MlMode.ACTIVE && decisionAggregator != null) {
                        var aggregated = decisionAggregator.combine(totalScore, decision, scored.get(), aiSnapshot);
                        totalScore = aggregated.totalScore();
                        decision = aggregated.decision();
                    }
                } else {
                    metrics.modelFailure();
                    if (!aiSnapshot.failOpen() && decision == Decision.ALLOW) {
                        decision = Decision.REVIEW;
                    }
                }
            } catch (RuntimeException e) {
                metrics.modelFailure();
                if (!aiSnapshot.failOpen() && decision == Decision.ALLOW) {
                    decision = Decision.REVIEW;
                }
            }
        }

        long durationMillis = Math.max(0, clock.millis() - startedMillis);
        metrics.evaluationDuration(decision, durationMillis);
        metrics.decision(decision);

        var evaluation = new Evaluation(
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
        return new EngineResult(evaluation, modelScore, features, aiSnapshot);
    }
}
