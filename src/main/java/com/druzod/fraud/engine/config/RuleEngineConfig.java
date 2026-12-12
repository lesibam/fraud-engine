package com.druzod.fraud.engine.config;

import com.druzod.fraud.engine.application.engine.DecisionPolicy;
import com.druzod.fraud.engine.application.engine.DefaultDecisionPolicy;
import com.druzod.fraud.engine.application.engine.DefaultScoreAggregator;
import com.druzod.fraud.engine.application.engine.ErrorPolicy;
import com.druzod.fraud.engine.application.engine.EvaluationMetricsPort;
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
import com.druzod.fraud.engine.application.usecase.ReplayEvaluationsUseCase;
import com.druzod.fraud.engine.application.usecase.ReplayEvaluationsUseCaseImpl;
import com.druzod.fraud.engine.application.usecase.SearchFlagsUseCase;
import com.druzod.fraud.engine.application.usecase.SearchFlagsUseCaseImpl;
import com.druzod.fraud.engine.config.properties.FraudEngineProperties;
import com.druzod.fraud.engine.domain.port.EvaluationRepositoryPort;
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
        com.druzod.fraud.engine.config.properties.MockProducerProperties.class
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
    HistoryLoader historyLoader(TransactionRepositoryPort transactions, FraudEngineProperties properties) {
        return new HistoryLoaderImpl(transactions,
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
        return new DefaultDecisionPolicy(
                properties.decision().reviewThreshold(), properties.decision().blockThreshold(), policy);
    }

    @Bean
    com.druzod.fraud.engine.application.engine.IdGenerator idGenerator() {
        // UUIDv7: time-ordered for index locality (guide §4.1).
        return () -> com.github.f4b6a3.uuid.UuidCreator.getTimeOrderedEpoch();
    }

    @Bean
    RuleEngine ruleEngine(RuleRegistry registry, HistoryLoader historyLoader, ScoreAggregator scoreAggregator,
                          DecisionPolicy decisionPolicy, EvaluationMetricsPort metrics, Clock clock,
                          com.druzod.fraud.engine.application.engine.IdGenerator idGenerator) {
        return new RuleEngineImpl(registry, historyLoader, scoreAggregator, decisionPolicy, metrics, clock, idGenerator);
    }

    @Bean
    EvaluateTransactionUseCase evaluateTransactionUseCase(
            ProcessedEventPort processedEvents, TransactionRepositoryPort transactions,
            EvaluationRepositoryPort evaluations, RuleEngine engine,
            TransactionTemplate transactionTemplate,
            EvaluationMetricsPort metrics) {
        var impl = new EvaluateTransactionUseCaseImpl(processedEvents, transactions, evaluations, engine);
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

}
