package com.druzod.fraud.engine.config;

import com.druzod.fraud.engine.application.engine.AiConfigurationProvider;
import com.druzod.fraud.engine.application.engine.AiConfigurationProviderImpl;
import com.druzod.fraud.engine.application.engine.DecisionAggregator;
import com.druzod.fraud.engine.application.engine.DecisionPolicy;
import com.druzod.fraud.engine.application.engine.DefaultDecisionAggregator;
import com.druzod.fraud.engine.application.engine.DefaultDecisionPolicy;
import com.druzod.fraud.engine.application.engine.DefaultScoreAggregator;
import com.druzod.fraud.engine.application.engine.ErrorPolicy;
import com.druzod.fraud.engine.application.engine.EvaluationMetricsPort;
import com.druzod.fraud.engine.application.engine.FeatureExtractor;
import com.druzod.fraud.engine.application.engine.FeatureExtractorImpl;
import com.druzod.fraud.engine.application.engine.HistoryLoader;
import com.druzod.fraud.engine.application.engine.HistoryLoaderImpl;
import com.druzod.fraud.engine.application.engine.RuleEngine;
import com.druzod.fraud.engine.application.engine.RuleEngineImpl;
import com.druzod.fraud.engine.application.engine.RuleRegistry;
import com.druzod.fraud.engine.application.engine.RuleRegistryImpl;
import com.druzod.fraud.engine.application.engine.ScoreAggregator;
import com.druzod.fraud.engine.application.usecase.CustomerRiskSummaryUseCase;
import com.druzod.fraud.engine.application.usecase.CustomerRiskSummaryUseCaseImpl;
import com.druzod.fraud.engine.application.usecase.EvaluateTransactionUseCase;
import com.druzod.fraud.engine.application.usecase.EvaluateTransactionUseCaseImpl;
import com.druzod.fraud.engine.application.usecase.GetEvaluationUseCase;
import com.druzod.fraud.engine.application.usecase.GetEvaluationUseCaseImpl;
import com.druzod.fraud.engine.application.usecase.ManageRulesUseCase;
import com.druzod.fraud.engine.application.usecase.ManageRulesUseCaseImpl;
import com.druzod.fraud.engine.domain.rule.RuleId;
import com.druzod.fraud.engine.application.usecase.ReplayEvaluationsUseCase;
import com.druzod.fraud.engine.application.usecase.ReplayEvaluationsUseCaseImpl;
import com.druzod.fraud.engine.application.usecase.SearchFlagsUseCase;
import com.druzod.fraud.engine.application.usecase.SearchFlagsUseCaseImpl;
import com.druzod.fraud.engine.application.usecase.ExportFeaturesUseCase;
import com.druzod.fraud.engine.application.usecase.ExportFeaturesUseCaseImpl;
import com.druzod.fraud.engine.application.usecase.GenerateAnalystSummaryUseCase;
import com.druzod.fraud.engine.application.usecase.GenerateAnalystSummaryUseCaseImpl;
import com.druzod.fraud.engine.application.usecase.ManageAiConfigUseCase;
import com.druzod.fraud.engine.application.usecase.ManageAiConfigUseCaseImpl;
import com.druzod.fraud.engine.application.usecase.RecordOutcomeUseCase;
import com.druzod.fraud.engine.application.usecase.RecordOutcomeUseCaseImpl;
import com.druzod.fraud.engine.application.usecase.RulePerformanceUseCase;
import com.druzod.fraud.engine.application.usecase.RulePerformanceUseCaseImpl;
import com.druzod.fraud.engine.config.properties.FraudEngineProperties;
import com.druzod.fraud.engine.domain.model.AiConfigSnapshot;
import com.druzod.fraud.engine.domain.model.MlMode;
import com.druzod.fraud.engine.domain.port.AiConfigPort;
import com.druzod.fraud.engine.domain.port.AnalystAssistantPort;
import com.druzod.fraud.engine.domain.port.AnomalyScorerPort;
import com.druzod.fraud.engine.domain.port.EvaluationRepositoryPort;
import com.druzod.fraud.engine.domain.port.MlScorePort;
import com.druzod.fraud.engine.domain.port.ModelScorerPort;
import com.druzod.fraud.engine.domain.port.OutcomeRepositoryPort;
import com.druzod.fraud.engine.domain.port.ProcessedEventPort;
import com.druzod.fraud.engine.domain.port.RuleDefinitionPort;
import com.druzod.fraud.engine.domain.port.TransactionRepositoryPort;
import com.druzod.fraud.engine.domain.rule.FraudRule;
import com.druzod.fraud.engine.domain.rules.AmountThresholdRule;
import com.druzod.fraud.engine.domain.rules.BlocklistRule;
import com.druzod.fraud.engine.domain.rules.ImpossibleTravelRule;
import com.druzod.fraud.engine.domain.rules.NewMerchantHighValueRule;
import com.druzod.fraud.engine.domain.rules.SpendingSpikeRule;
import com.druzod.fraud.engine.domain.rules.StructuringRule;
import com.druzod.fraud.engine.domain.rules.VelocityAmountRule;
import com.druzod.fraud.engine.domain.rules.VelocityCountRule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.List;

/**
 * Phase 3 wiring. The application layer is framework-free plain classes; every bean is
 * constructed here (the only place @Configuration/@Bean appear, §3.1). Rules are plain
 * domain classes instantiated as beans (see ADR 0005).
 */
@Configuration
@EnableConfigurationProperties({
        FraudEngineProperties.class,
        com.druzod.fraud.engine.config.properties.MockProducerProperties.class,
        com.druzod.fraud.engine.config.properties.FraudAiProperties.class
})
public class RuleEngineConfig {

    private static final Logger log = LoggerFactory.getLogger(RuleEngineConfig.class);

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    // --- Rule beans (discovered by RuleRegistryImpl via List<FraudRule>) ---
    @Bean FraudRule amountThresholdRule() { return new AmountThresholdRule(); }
    @Bean FraudRule velocityCountRule() { return new VelocityCountRule(); }
    @Bean FraudRule velocityAmountRule() { return new VelocityAmountRule(); }
    @Bean FraudRule impossibleTravelRule() { return new ImpossibleTravelRule(); }
    @Bean FraudRule spendingSpikeRule() { return new SpendingSpikeRule(); }
    @Bean FraudRule newMerchantHighValueRule() { return new NewMerchantHighValueRule(); }
    @Bean FraudRule blocklistRule() { return new BlocklistRule(); }
    @Bean FraudRule structuringRule() { return new StructuringRule(); }

    @Bean
    RuleRegistry ruleRegistry(RuleDefinitionPort ruleDefinitions, List<FraudRule> ruleBeans,
                              EvaluationMetricsPort metrics) {
        var registry = new RuleRegistryImpl(ruleDefinitions, ruleBeans, metrics);
        registry.reload();
        log.info("rule registry loaded: {} enabled definition(s), ruleset {}",
                registry.snapshot().rulesById().size(), registry.snapshot().rulesetVersion().value());
        return registry;
    }

    @Bean
    HistoryLoader historyLoader(TransactionRepositoryPort transactions,
                                com.druzod.fraud.engine.domain.port.AuthAttemptPort authAttempts,
                                com.druzod.fraud.engine.domain.port.AccountFlowPort accountFlows,
                                FraudEngineProperties properties) {
        return new HistoryLoaderImpl(transactions, authAttempts, accountFlows,
                properties.history().maxLookback(), properties.history().maxTransactions());
    }

    @Bean
    ScoreAggregator scoreAggregator() {
        return new DefaultScoreAggregator();
    }

    @Bean
    DecisionPolicy decisionPolicy(FraudEngineProperties properties) {
        ErrorPolicy policy = "fail-closed".equalsIgnoreCase(properties.onRuleError())
                ? ErrorPolicy.FAIL_CLOSED : ErrorPolicy.FAIL_OPEN;
        var mandatory = properties.decision().mandatoryBlockRuleIds().stream()
                .map(RuleId::new).collect(java.util.stream.Collectors.toSet());
        return new DefaultDecisionPolicy(
                properties.decision().reviewThreshold(), properties.decision().blockThreshold(), policy, mandatory);
    }

    @Bean
    com.druzod.fraud.engine.application.engine.IdGenerator idGenerator() {
        // UUIDv7: time-ordered for index locality (guide §4.1).
        return () -> com.github.f4b6a3.uuid.UuidCreator.getTimeOrderedEpoch();
    }

    @Bean
    FeatureExtractor featureExtractor() {
        return new FeatureExtractorImpl();
    }

    @Bean
    DecisionAggregator decisionAggregator(FraudEngineProperties properties) {
        return new DefaultDecisionAggregator(
                properties.decision().reviewThreshold(), properties.decision().blockThreshold());
    }

    @Bean
    AiConfigurationProvider aiConfigurationProvider(
            AiConfigPort aiConfigPort,
            com.druzod.fraud.engine.config.properties.FraudAiProperties aiProps) {
        return new AiConfigurationProviderImpl(aiConfigPort, initialAiSnapshot(aiProps));
    }

    private AiConfigSnapshot initialAiSnapshot(com.druzod.fraud.engine.config.properties.FraudAiProperties aiProps) {
        var ml = aiProps.ml();
        MlMode mode;
        try {
            mode = MlMode.valueOf(String.valueOf(ml.mode()).trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            log.warn("invalid fraud.ai.ml.mode '{}' — falling back to OFF", ml.mode());
            mode = MlMode.OFF;
        }
        boolean mlOn = aiProps.enabled() && ml.enabled() && mode != MlMode.OFF;
        return new AiConfigSnapshot(
                mlOn, mlOn ? mode : MlMode.OFF,
                aiProps.enabled() && aiProps.analyst().enabled(),
                ml.anomaly().enabled(),
                ml.modelVersion(), com.druzod.fraud.engine.domain.model.FraudFeatureVector.SCHEMA_V1, 0,
                ml.scoring().minimumConfidence(), ml.scoring().reviewBandOnly(), ml.scoring().failOpen());
    }

    @Bean
    RuleEngine ruleEngine(RuleRegistry registry, HistoryLoader historyLoader, ScoreAggregator scoreAggregator,
                          DecisionPolicy decisionPolicy, EvaluationMetricsPort metrics, Clock clock,
                          com.druzod.fraud.engine.application.engine.IdGenerator idGenerator,
                          FeatureExtractor featureExtractor, ModelScorerPort modelScorer,
                          AiConfigurationProvider aiProvider, DecisionAggregator decisionAggregator) {
        return new RuleEngineImpl(registry, historyLoader, scoreAggregator, decisionPolicy, metrics, clock,
                idGenerator, featureExtractor, modelScorer, aiProvider, decisionAggregator);
    }

    @Bean
    EvaluateTransactionUseCase evaluateTransactionUseCase(
            ProcessedEventPort processedEvents, TransactionRepositoryPort transactions,
            EvaluationRepositoryPort evaluations, RuleEngine engine,
            TransactionTemplate transactionTemplate,
            EvaluationMetricsPort metrics, MlScorePort mlScores) {
        var impl = new EvaluateTransactionUseCaseImpl(processedEvents, transactions, evaluations, engine, mlScores);
        // Publishing is via the transactional outbox (OutboxRelay), not here.
        return new TransactionalEvaluateUseCase(impl, transactionTemplate, metrics);
    }

    @Bean
    GetEvaluationUseCase getEvaluationUseCase(EvaluationRepositoryPort evaluations) {
        return new GetEvaluationUseCaseImpl(evaluations);
    }

    @Bean
    SearchFlagsUseCase searchFlagsUseCase(EvaluationRepositoryPort evaluations) {
        return new SearchFlagsUseCaseImpl(evaluations);
    }

    @Bean
    CustomerRiskSummaryUseCase customerRiskSummaryUseCase(EvaluationRepositoryPort evaluations) {
        return new CustomerRiskSummaryUseCaseImpl(evaluations);
    }

    @Bean
    ManageRulesUseCase manageRulesUseCase(RuleDefinitionPort ruleDefinitions,
                                          EvaluationRepositoryPort evaluations, RuleRegistry registry) {
        return new ManageRulesUseCaseImpl(ruleDefinitions, evaluations, registry);
    }

    @Bean
    ReplayEvaluationsUseCase replayEvaluationsUseCase(TransactionRepositoryPort transactions,
                                                      EvaluationRepositoryPort evaluations, RuleEngine engine) {
        return new ReplayEvaluationsUseCaseImpl(transactions, evaluations, engine);
    }

    // --- AI/ML Stage 1-6 wiring (all OFF by default; see FraudAiProperties) ---

    @Bean
    @org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean(AnalystAssistantPort.class)
    AnalystAssistantPort disabledAnalystAssistant() {
        return evaluation -> java.util.Optional.empty();
    }

    @Bean
    AnomalyScorerPort disabledAnomalyScorer() {
        return features -> java.util.Optional.empty();
    }

    @Bean
    RecordOutcomeUseCase recordOutcomeUseCase(OutcomeRepositoryPort outcomes,
                                               EvaluationRepositoryPort evaluations, Clock clock) {
        return new RecordOutcomeUseCaseImpl(outcomes, evaluations, clock);
    }

    @Bean
    RulePerformanceUseCase rulePerformanceUseCase(OutcomeRepositoryPort outcomes) {
        return new RulePerformanceUseCaseImpl(outcomes);
    }

    @Bean
    ManageAiConfigUseCase manageAiConfigUseCase(AiConfigurationProvider aiProvider) {
        return new ManageAiConfigUseCaseImpl(aiProvider);
    }

    @Bean
    GenerateAnalystSummaryUseCase generateAnalystSummaryUseCase(
            AnalystAssistantPort assistant,
            com.druzod.fraud.engine.domain.port.AnalystSummaryPort summaries,
            EvaluationRepositoryPort evaluations,
            AiConfigurationProvider aiProvider,
            EvaluationMetricsPort metrics, Clock clock,
            com.druzod.fraud.engine.config.properties.FraudAiProperties aiProps,
            com.druzod.fraud.engine.application.engine.IdGenerator idGenerator,
            @org.springframework.beans.factory.annotation.Value("${spring.ai.ollama.chat.model:llama3.2:1b-instruct-q4_K_M}") String ollamaModel,
            @org.springframework.beans.factory.annotation.Value("${spring.ai.openai.chat.options.model:gpt-4o-mini}") String openAiModel) {
        String model = aiProps.analyst().model().isBlank()
                ? ("OLLAMA".equalsIgnoreCase(aiProps.analyst().provider()) ? ollamaModel : openAiModel)
                : aiProps.analyst().model();
        return new GenerateAnalystSummaryUseCaseImpl(assistant, summaries, evaluations, aiProvider,
                metrics, clock, aiProps.analyst().provider(), model, idGenerator);
    }

    @Bean
    ExportFeaturesUseCase exportFeaturesUseCase(TransactionRepositoryPort transactions,
                                                EvaluationRepositoryPort evaluations,
                                                OutcomeRepositoryPort outcomes,
                                                HistoryLoader historyLoader,
                                                FeatureExtractor featureExtractor) {
        return new ExportFeaturesUseCaseImpl(transactions, evaluations, outcomes, historyLoader, featureExtractor);
    }
}
