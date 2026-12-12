package com.druzod.fraud.engine.application.usecase;

import com.druzod.fraud.engine.application.engine.AiConfigurationProvider;
import com.druzod.fraud.engine.application.engine.EvaluationMetricsPort;
import com.druzod.fraud.engine.domain.model.EvaluationId;
import com.druzod.fraud.engine.domain.model.PersistedAnalystSummary;
import com.druzod.fraud.engine.domain.port.AnalystAssistantPort;
import com.druzod.fraud.engine.domain.port.AnalystSummaryPort;
import com.druzod.fraud.engine.domain.port.EvaluationRepositoryPort;
import com.druzod.fraud.engine.application.engine.IdGenerator;

import java.time.Clock;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Analyst copilot orchestration (Stage 6). The assistant is advisory only: its output is
 * validated (blank/oversized summaries rejected), persisted separately from the decision,
 * and can never modify fraud outcomes. Provider failures surface as exceptions to the REST
 * layer (502); a disabled assistant yields empty.
 */
public final class GenerateAnalystSummaryUseCaseImpl implements GenerateAnalystSummaryUseCase {

    static final int MAX_SUMMARY_CHARS = 8_000;

    private final AnalystAssistantPort assistant;
    private final AnalystSummaryPort summaries;
    private final EvaluationRepositoryPort evaluations;
    private final AiConfigurationProvider aiProvider;
    private final EvaluationMetricsPort metrics;
    private final Clock clock;
    private final String providerName;
    private final String modelName;
    private final IdGenerator idGenerator;

    public GenerateAnalystSummaryUseCaseImpl(AnalystAssistantPort assistant,
                                             AnalystSummaryPort summaries,
                                             EvaluationRepositoryPort evaluations,
                                             AiConfigurationProvider aiProvider,
                                             EvaluationMetricsPort metrics,
                                             Clock clock,
                                             String providerName,
                                             String modelName,
                                             IdGenerator idGenerator) {
        this.assistant = Objects.requireNonNull(assistant, "assistant");
        this.summaries = Objects.requireNonNull(summaries, "summaries");
        this.evaluations = Objects.requireNonNull(evaluations, "evaluations");
        this.aiProvider = Objects.requireNonNull(aiProvider, "aiProvider");
        this.metrics = metrics == null ? EvaluationMetricsPort.noop() : metrics;
        this.clock = Objects.requireNonNull(clock, "clock");
        this.providerName = providerName == null ? "disabled" : providerName;
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.modelName = modelName == null ? "none" : modelName;
    }

    @Override
    public Optional<PersistedAnalystSummary> generate(UUID evaluationId, String actor) {
        if (!aiProvider.snapshot().analystEnabled()) {
            return Optional.empty();
        }
        var evaluation = evaluations.findById(new EvaluationId(evaluationId))
                .orElseThrow(() -> new NoSuchElementException("Evaluation not found: " + evaluationId));
        var summary = assistant.summarize(evaluation)
                .orElseThrow(() -> new IllegalStateException("analyst assistant unavailable"));
        // Structured output is not proof of correctness: validate sender-side too.
        if (summary.summary() == null || summary.summary().isBlank()
                || summary.summary().length() > MAX_SUMMARY_CHARS) {
            throw new IllegalStateException("analyst summary failed validation (blank or oversized)");
        }
        var persisted = new PersistedAnalystSummary(
                idGenerator.newId(), evaluationId, providerName, modelName,
                summary, clock.instant());
        var saved = summaries.save(persisted);
        metrics.analystSummaryGenerated(providerName);
        return Optional.of(saved);
    }

    @Override
    public List<PersistedAnalystSummary> history(UUID evaluationId) {
        return summaries.findByEvaluationId(evaluationId);
    }
}
