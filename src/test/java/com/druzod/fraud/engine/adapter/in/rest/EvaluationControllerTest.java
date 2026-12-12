package com.druzod.fraud.engine.adapter.in.rest;

import com.druzod.fraud.engine.application.dto.EvaluateTransactionCommand;
import com.druzod.fraud.engine.application.dto.EvaluationResult;
import com.druzod.fraud.engine.application.usecase.EvaluateTransactionUseCase;
import com.druzod.fraud.engine.application.usecase.GetEvaluationUseCase;
import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.Decision;
import com.druzod.fraud.engine.domain.model.Evaluation;
import com.druzod.fraud.engine.domain.model.EvaluationId;
import com.druzod.fraud.engine.domain.model.FraudFlag;
import com.druzod.fraud.engine.domain.model.RulesetVersion;
import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.model.TransactionId;
import com.druzod.fraud.engine.domain.rule.RuleId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@org.springframework.test.context.ContextConfiguration(classes = {EvaluationController.class, ApiExceptionHandler.class})
@WebMvcTest(controllers = EvaluationController.class, excludeFilters = @org.springframework.context.annotation.ComponentScan.Filter(
        type = org.springframework.context.annotation.FilterType.REGEX,
        pattern = {
                "com\\.druzod\\.fraud\\.engine\\.config\\..*",
                "com\\.druzod\\.fraud\\.engine\\.adapter\\.in\\.kafka\\..*",
                "com\\.druzod\\.fraud\\.engine\\.adapter\\.in\\.ui\\..*",
                "com\\.druzod\\.fraud\\.engine\\.adapter\\.out\\..*",
                "com\\.druzod\\.fraud\\.engine\\.application\\..*"
        }))
@Import(ApiExceptionHandler.class)
class EvaluationControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    EvaluateTransactionUseCase evaluateTransactionUseCase;

    @MockitoBean
    GetEvaluationUseCase getEvaluationUseCase;

    private static final String TX_ID = "0193f2a1-7c4e-7a3b-9f21-1d4c8e6b2a91";

    private Evaluation sampleEvaluation(TransactionId txId) {
        return new Evaluation(
                new EvaluationId(UUID.randomUUID()),
                txId,
                new CustomerId("CUST-1"),
                new RulesetVersion("abc123"),
                Decision.REVIEW,
                35,
                List.of(new FraudFlag(new RuleId("amount-threshold"), 1, Severity.HIGH, 35,
                        "Amount exceeds threshold", Map.of("amount", 30000), false)),
                List.of(),
                Instant.parse("2026-12-12T10:00:00Z"),
                12L);
    }

    private String validBody(String transactionId) {
        return """
                {
                  "transactionId": %s,
                  "externalId": "TXN-1",
                  "customerId": "CUST-1",
                  "amount": "30000.00",
                  "currency": "ZAR",
                  "merchantId": "MER-1",
                  "merchantCategoryCode": "5812",
                  "country": "ZA",
                  "channel": "CARD_NOT_PRESENT",
                  "deviceId": "dev-1",
                  "category": "ENTERTAINMENT",
                  "occurredAt": "2026-12-12T09:59:00Z"
                }
                """.formatted(transactionId == null ? "null" : "\"" + transactionId + "\"");
    }

    @Test
    void postEvaluationsHappyPathReturns200WithMappedResponse() throws Exception {
        TransactionId txId = TransactionId.of(TX_ID);
        when(evaluateTransactionUseCase.handle(any(EvaluateTransactionCommand.class)))
                .thenReturn(EvaluationResult.evaluated(sampleEvaluation(txId)));

        mockMvc.perform(post("/api/v1/evaluations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody(TX_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value("REVIEW"))
                .andExpect(jsonPath("$.totalScore").value(35))
                .andExpect(jsonPath("$.customerId").value("CUST-1"))
                .andExpect(jsonPath("$.flags[0].ruleId").value("amount-threshold"))
                .andExpect(jsonPath("$.flags[0].severity").value("HIGH"))
                .andExpect(jsonPath("$.outcome").value("EVALUATED"));

        ArgumentCaptor<EvaluateTransactionCommand> captor = ArgumentCaptor.forClass(EvaluateTransactionCommand.class);
        verify(evaluateTransactionUseCase).handle(captor.capture());
        assertThat(captor.getValue().transaction().customerId().value()).isEqualTo("CUST-1");
        assertThat(captor.getValue().transaction().amount().amount().toPlainString()).isEqualTo("30000.0000");
        assertThat(captor.getValue().isKafkaEvent()).isFalse();
    }

    @Test
    void postEvaluationsGeneratesTransactionIdWhenAbsent() throws Exception {
        when(evaluateTransactionUseCase.handle(any(EvaluateTransactionCommand.class)))
                .thenAnswer(invocation -> {
                    EvaluateTransactionCommand cmd = invocation.getArgument(0);
                    return EvaluationResult.evaluated(sampleEvaluation(cmd.transaction().id()));
                });

        mockMvc.perform(post("/api/v1/evaluations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody(null)))
                .andExpect(status().isOk());

        ArgumentCaptor<EvaluateTransactionCommand> captor = ArgumentCaptor.forClass(EvaluateTransactionCommand.class);
        verify(evaluateTransactionUseCase).handle(captor.capture());
        assertThat(captor.getValue().transaction().id().value()).isNotNull();
    }

    @Test
    void postEvaluationsAlreadyProcessedReturnsExistingEvaluation() throws Exception {
        TransactionId txId = TransactionId.of(TX_ID);
        when(evaluateTransactionUseCase.handle(any(EvaluateTransactionCommand.class)))
                .thenReturn(EvaluationResult.alreadyProcessed());
        when(getEvaluationUseCase.handle(txId)).thenReturn(Optional.of(sampleEvaluation(txId)));

        mockMvc.perform(post("/api/v1/evaluations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody(TX_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("ALREADY_PROCESSED"))
                .andExpect(jsonPath("$.decision").value("REVIEW"));
    }

    @Test
    void postEvaluationsInvalidMccReturns400Problem() throws Exception {
        String body = validBody(TX_ID).replace("5812", "58X2");
        mockMvc.perform(post("/api/v1/evaluations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errors[0].field").value("merchantCategoryCode"));
        verify(evaluateTransactionUseCase, never()).handle(any());
    }

    @Test
    void postEvaluationsMissingRequiredFieldReturns400Problem() throws Exception {
        String body = validBody(TX_ID).replace("\"customerId\": \"CUST-1\",", "");
        mockMvc.perform(post("/api/v1/evaluations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors[0].field").value("customerId"));
    }

    @Test
    void postEvaluationsNegativeAmountReturns400Problem() throws Exception {
        String body = validBody(TX_ID).replace("30000.00", "-5");
        mockMvc.perform(post("/api/v1/evaluations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());
        verify(evaluateTransactionUseCase, never()).handle(any());
    }

    @Test
    void getEvaluationHappyPath() throws Exception {
        TransactionId txId = TransactionId.of(TX_ID);
        when(getEvaluationUseCase.handle(txId)).thenReturn(Optional.of(sampleEvaluation(txId)));

        mockMvc.perform(get("/api/v1/evaluations/" + TX_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId").value(TX_ID))
                .andExpect(jsonPath("$.decision").value("REVIEW"));
    }

    @Test
    void getEvaluationNotFoundReturns404Problem() throws Exception {
        when(getEvaluationUseCase.handle(any())).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/evaluations/" + TX_ID))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void getEvaluationInvalidUuidReturns400Problem() throws Exception {
        mockMvc.perform(get("/api/v1/evaluations/not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }
}
