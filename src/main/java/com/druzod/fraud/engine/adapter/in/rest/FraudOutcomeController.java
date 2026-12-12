package com.druzod.fraud.engine.adapter.in.rest;

import com.druzod.fraud.engine.adapter.in.rest.dto.AnalystSummaryResponse;
import com.druzod.fraud.engine.adapter.in.rest.dto.FeatureExportItemResponse;
import com.druzod.fraud.engine.adapter.in.rest.dto.OutcomeResponse;
import com.druzod.fraud.engine.adapter.in.rest.dto.RecordOutcomeRequest;
import com.druzod.fraud.engine.adapter.in.rest.dto.RulePerformanceResponse;
import com.druzod.fraud.engine.application.dto.RecordOutcomeCommand;
import com.druzod.fraud.engine.application.usecase.ExportFeaturesUseCase;
import com.druzod.fraud.engine.application.usecase.GenerateAnalystSummaryUseCase;
import com.druzod.fraud.engine.application.usecase.RecordOutcomeUseCase;
import com.druzod.fraud.engine.application.usecase.RulePerformanceUseCase;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

/** Stage 1 outcome capture + reporting, Stage 6 analyst summary, Stage 2 feature export (all under /fraud). */
@RestController
@RequestMapping("/api/v1/fraud")
public class FraudOutcomeController {

    private final RecordOutcomeUseCase recordOutcomeUseCase;
    private final RulePerformanceUseCase rulePerformanceUseCase;
    private final GenerateAnalystSummaryUseCase analystSummaryUseCase;
    private final ExportFeaturesUseCase exportFeaturesUseCase;

    public FraudOutcomeController(RecordOutcomeUseCase recordOutcomeUseCase,
                                  RulePerformanceUseCase rulePerformanceUseCase,
                                  GenerateAnalystSummaryUseCase analystSummaryUseCase,
                                  ExportFeaturesUseCase exportFeaturesUseCase) {
        this.recordOutcomeUseCase = recordOutcomeUseCase;
        this.rulePerformanceUseCase = rulePerformanceUseCase;
        this.analystSummaryUseCase = analystSummaryUseCase;
        this.exportFeaturesUseCase = exportFeaturesUseCase;
    }

    @PostMapping("/evaluations/{evaluationId}/outcome")
    public OutcomeResponse recordOutcome(@PathVariable UUID evaluationId,
                                         @Valid @RequestBody RecordOutcomeRequest request) {
        var outcome = recordOutcomeUseCase.record(new RecordOutcomeCommand(
                evaluationId, request.outcome(), request.reason(), request.source(), ActorResolver.actor()));
        return OutcomeResponse.from(outcome);
    }

    @GetMapping("/evaluations/{evaluationId}/outcome")
    public OutcomeResponse latestOutcome(@PathVariable UUID evaluationId) {
        return recordOutcomeUseCase.latest(evaluationId)
                .map(OutcomeResponse::from)
                .orElseThrow(() -> new NoSuchElementException("No outcome recorded for evaluation: " + evaluationId));
    }

    @GetMapping("/evaluations/{evaluationId}/outcome/history")
    public List<OutcomeResponse> outcomeHistory(@PathVariable UUID evaluationId) {
        return recordOutcomeUseCase.history(evaluationId).stream().map(OutcomeResponse::from).toList();
    }

    /** Generate an analyst summary (503 when the assistant is disabled/unavailable; never affects the decision). */
    @PostMapping("/evaluations/{evaluationId}/analyst-summary")
    public AnalystSummaryResponse generateSummary(@PathVariable UUID evaluationId) {
        return analystSummaryUseCase.generate(evaluationId, ActorResolver.actor())
                .map(AnalystSummaryResponse::from)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.SERVICE_UNAVAILABLE, "Analyst assistant is disabled or unavailable"));
    }

    @GetMapping("/evaluations/{evaluationId}/analyst-summary")
    public List<AnalystSummaryResponse> summaryHistory(@PathVariable UUID evaluationId) {
        return AnalystSummaryResponse.fromAll(analystSummaryUseCase.history(evaluationId));
    }

    /** Rule performance by outcome attribution. Defaults: last 30 days. */
    @GetMapping("/rules/performance")
    public List<RulePerformanceResponse> rulePerformance(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        Instant effectiveTo = to != null ? to : Instant.now();
        Instant effectiveFrom = from != null ? from : effectiveTo.minusSeconds(30L * 24 * 3600);
        return rulePerformanceUseCase.handle(effectiveFrom, effectiveTo).stream()
                .map(RulePerformanceResponse::from).toList();
    }

    /** Labeled historical feature export for the offline training pipeline (Stage 2/3). */
    @GetMapping("/ml/feature-export")
    public List<FeatureExportItemResponse> featureExport(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "1000") int limit) {
        return exportFeaturesUseCase.handle(from, to, limit).stream()
                .map(FeatureExportItemResponse::from).toList();
    }
}
