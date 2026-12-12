package com.druzod.fraud.engine.adapter.in.rest;

import com.druzod.fraud.engine.application.usecase.CustomerRiskSummaryUseCase;
import com.druzod.fraud.engine.application.usecase.SearchFlagsUseCase;
import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.Decision;
import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.model.TransactionId;
import com.druzod.fraud.engine.domain.port.CustomerRiskSummary;
import com.druzod.fraud.engine.domain.port.FlagPage;
import com.druzod.fraud.engine.domain.port.FlagQuery;
import com.druzod.fraud.engine.domain.port.FlagView;
import com.druzod.fraud.engine.domain.rule.RuleId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@org.springframework.test.context.ContextConfiguration(classes = {FlagController.class, ApiExceptionHandler.class})
@WebMvcTest(controllers = FlagController.class, excludeFilters = @org.springframework.context.annotation.ComponentScan.Filter(
        type = org.springframework.context.annotation.FilterType.REGEX,
        pattern = {
                "com\\.druzod\\.fraud\\.engine\\.config\\..*",
                "com\\.druzod\\.fraud\\.engine\\.adapter\\.in\\.kafka\\..*",
                "com\\.druzod\\.fraud\\.engine\\.adapter\\.in\\.ui\\..*",
                "com\\.druzod\\.fraud\\.engine\\.adapter\\.out\\..*",
                "com\\.druzod\\.fraud\\.engine\\.application\\..*"
        }))
@Import(ApiExceptionHandler.class)
class FlagControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    SearchFlagsUseCase searchFlagsUseCase;

    @MockitoBean
    CustomerRiskSummaryUseCase customerRiskSummaryUseCase;

    private FlagView sampleFlag(UUID flagId) {
        return new FlagView(flagId, TransactionId.of("0193f2a1-7c4e-7a3b-9f21-1d4c8e6b2a91"),
                new CustomerId("CUST-1"), new RuleId("velocity-count"), 1, Severity.MEDIUM, 25,
                "7 transactions in 10 minutes, limit is 5", Map.of("count", 7),
                false, Decision.REVIEW,
                Instant.parse("2026-12-12T09:59:00Z"), Instant.parse("2026-12-12T10:00:00Z"));
    }

    @Test
    void searchFlagsHappyPathMapsPage() throws Exception {
        UUID flagId = UUID.randomUUID();
        when(searchFlagsUseCase.handle(any(FlagQuery.class)))
                .thenReturn(new FlagPage(List.of(sampleFlag(flagId)), Optional.of("next-1"), true));

        mockMvc.perform(get("/api/v1/flags").param("customerId", "CUST-1").param("limit", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].flagId").value(flagId.toString()))
                .andExpect(jsonPath("$.items[0].ruleId").value("velocity-count"))
                .andExpect(jsonPath("$.items[0].severity").value("MEDIUM"))
                .andExpect(jsonPath("$.items[0].transactionDecision").value("REVIEW"))
                .andExpect(jsonPath("$.nextCursor").value("next-1"))
                .andExpect(jsonPath("$.hasMore").value(true));

        ArgumentCaptor<FlagQuery> captor = ArgumentCaptor.forClass(FlagQuery.class);
        verify(searchFlagsUseCase).handle(captor.capture());
        assertThat(captor.getValue().customerId()).contains(new CustomerId("CUST-1"));
        assertThat(captor.getValue().limit()).isEqualTo(10);
        assertThat(captor.getValue().includeShadow()).isFalse();
    }

    @Test
    void searchFlagsLimitIsClampedTo200ByFlagQuery() throws Exception {
        when(searchFlagsUseCase.handle(any(FlagQuery.class)))
                .thenReturn(new FlagPage(List.of(), Optional.empty(), false));

        mockMvc.perform(get("/api/v1/flags").param("limit", "999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray());

        ArgumentCaptor<FlagQuery> captor = ArgumentCaptor.forClass(FlagQuery.class);
        verify(searchFlagsUseCase).handle(captor.capture());
        assertThat(captor.getValue().limit()).isEqualTo(200);
    }

    @Test
    void searchFlagsFromAfterToReturns400Problem() throws Exception {
        mockMvc.perform(get("/api/v1/flags")
                        .param("from", "2026-12-12T10:00:00Z")
                        .param("to", "2026-12-12T09:00:00Z"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void searchFlagsInvalidCursorFromPersistenceReturns400Problem() throws Exception {
        when(searchFlagsUseCase.handle(any(FlagQuery.class)))
                .thenThrow(new IllegalArgumentException("Invalid cursor: not base64"));

        mockMvc.perform(get("/api/v1/flags").param("cursor", "garbage"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void getFlagByIdFoundViaSearch() throws Exception {
        UUID flagId = UUID.randomUUID();
        when(searchFlagsUseCase.findById(flagId))
                .thenReturn(Optional.of(sampleFlag(flagId)));

        mockMvc.perform(get("/api/v1/flags/" + flagId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.flagId").value(flagId.toString()))
                .andExpect(jsonPath("$.reason").value("7 transactions in 10 minutes, limit is 5"));

        verify(searchFlagsUseCase).findById(flagId);
    }

    @Test
    void getFlagByIdNotFoundReturns404Problem() throws Exception {
        when(searchFlagsUseCase.findById(any(UUID.class)))
                .thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/flags/" + UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void riskSummaryHappyPath() throws Exception {
        var summary = new CustomerRiskSummary(new CustomerId("CUST-1"), 10, 2, 80, 12.5,
                Map.of(Decision.ALLOW, 8L, Decision.BLOCK, 2L),
                Map.of(new RuleId("blocklist"), 2L));
        when(customerRiskSummaryUseCase.handle(any(), any(Duration.class))).thenReturn(summary);

        mockMvc.perform(get("/api/v1/customers/CUST-1/risk-summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId").value("CUST-1"))
                .andExpect(jsonPath("$.transactionCount").value(10))
                .andExpect(jsonPath("$.decisionCounts.BLOCK").value(2))
                .andExpect(jsonPath("$.topRules.blocklist").value(2))
                .andExpect(jsonPath("$.window").value("P30D"));

        ArgumentCaptor<Duration> captor = ArgumentCaptor.forClass(Duration.class);
        verify(customerRiskSummaryUseCase).handle(any(CustomerId.class), captor.capture());
        assertThat(captor.getValue()).isEqualTo(Duration.parse("P30D"));
    }

    @Test
    void riskSummaryInvalidWindowReturns400Problem() throws Exception {
        mockMvc.perform(get("/api/v1/customers/CUST-1/risk-summary").param("window", "banana"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }
}
