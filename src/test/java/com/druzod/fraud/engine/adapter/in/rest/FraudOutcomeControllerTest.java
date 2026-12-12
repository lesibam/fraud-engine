package com.druzod.fraud.engine.adapter.in.rest;

import com.druzod.fraud.engine.application.dto.AiConfigUpdateCommand;
import com.druzod.fraud.engine.application.usecase.*;
import com.druzod.fraud.engine.domain.model.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {FraudOutcomeController.class, AiAdminController.class})
@ContextConfiguration(classes = {FraudOutcomeController.class, AiAdminController.class, ApiExceptionHandler.class})
class FraudOutcomeControllerTest {

    @Autowired MockMvc mvc;

    @MockitoBean RecordOutcomeUseCase recordOutcomeUseCase;
    @MockitoBean RulePerformanceUseCase rulePerformanceUseCase;
    @MockitoBean GenerateAnalystSummaryUseCase analystSummaryUseCase;
    @MockitoBean ExportFeaturesUseCase exportFeaturesUseCase;
    @MockitoBean ManageAiConfigUseCase manageAiConfigUseCase;

    private EvaluationOutcome sampleOutcome(UUID evaluationId) {
        return new EvaluationOutcome(UUID.randomUUID(), evaluationId, new TransactionId(UUID.randomUUID()),
                FraudOutcome.CONFIRMED_FRAUD, "chargeback CB-1", "analyst-1",
                Instant.parse("2026-12-12T14:00:00Z"), "CHARGEBACK", 1);
    }

    @Test
    void recordOutcomeHappyPath() throws Exception {
        var evaluationId = UUID.randomUUID();
        when(recordOutcomeUseCase.record(any())).thenReturn(sampleOutcome(evaluationId));

        mvc.perform(post("/api/v1/fraud/evaluations/" + evaluationId + "/outcome")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"CONFIRMED_FRAUD\",\"reason\":\"Confirmed through chargeback\",\"source\":\"CHARGEBACK\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("CONFIRMED_FRAUD"))
                .andExpect(jsonPath("$.status").value("RECORDED"))
                .andExpect(jsonPath("$.version").value(1));
    }

    @Test
    void recordOutcomeUnknownEvaluationReturns404Problem() throws Exception {
        when(recordOutcomeUseCase.record(any()))
                .thenThrow(new NoSuchElementException("Evaluation not found: x"));

        mvc.perform(post("/api/v1/fraud/evaluations/" + UUID.randomUUID() + "/outcome")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"LEGITIMATE\",\"source\":\"MANUAL\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void recordOutcomeValidationRejectsBadSource() throws Exception {
        mvc.perform(post("/api/v1/fraud/evaluations/" + UUID.randomUUID() + "/outcome")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"LEGITIMATE\",\"source\":\"lower case!\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void analystSummaryDisabledReturns503() throws Exception {
        when(analystSummaryUseCase.generate(any(), any())).thenReturn(Optional.empty());

        mvc.perform(post("/api/v1/fraud/evaluations/" + UUID.randomUUID() + "/analyst-summary"))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void aiConfigGetAndUpdate() throws Exception {
        var snapshot = new AiConfigSnapshot(false, MlMode.OFF, false, false,
                "none", FraudFeatureVector.SCHEMA_V1, 0, 0.70, true, true);
        when(manageAiConfigUseCase.get()).thenReturn(snapshot);
        when(manageAiConfigUseCase.update(any(AiConfigUpdateCommand.class))).thenReturn(snapshot);

        mvc.perform(get("/api/v1/admin/ai-config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mlMode").value("OFF"))
                .andExpect(jsonPath("$.modelVersion").value("none"));

        mvc.perform(put("/api/v1/admin/ai-config")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"analystEnabled\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scoringConfigurationVersion").value(0));
    }

    @Test
    void rulePerformanceReturnsRows() throws Exception {
        when(rulePerformanceUseCase.handle(any(), any())).thenReturn(List.of(
                new RuleOutcomePerformance(new com.druzod.fraud.engine.domain.rule.RuleId("velocity-count"),
                        10, 3, 2, 1, 0.6)));

        mvc.perform(get("/api/v1/fraud/rules/performance")
                        .param("from", "2026-12-01T00:00:00Z").param("to", "2026-12-12T00:00:00Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].ruleId").value("velocity-count"))
                .andExpect(jsonPath("$[0].precision").value(0.6));
    }
}
