package com.druzod.fraud.engine.adapter.in.rest;

import com.druzod.fraud.engine.application.usecase.ManageRulesUseCase;
import com.druzod.fraud.engine.domain.port.RuleHitStats;
import com.druzod.fraud.engine.domain.rule.RuleDefinition;
import com.druzod.fraud.engine.domain.rule.RuleId;
import com.druzod.fraud.engine.domain.rule.RuleMode;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@org.springframework.test.context.ContextConfiguration(classes = {RuleAdminController.class, ApiExceptionHandler.class})
@WebMvcTest(controllers = RuleAdminController.class, excludeFilters = @org.springframework.context.annotation.ComponentScan.Filter(
        type = org.springframework.context.annotation.FilterType.REGEX,
        pattern = {
                "com\\.druzod\\.fraud\\.engine\\.config\\..*",
                "com\\.druzod\\.fraud\\.engine\\.adapter\\.in\\.kafka\\..*",
                "com\\.druzod\\.fraud\\.engine\\.adapter\\.in\\.ui\\..*",
                "com\\.druzod\\.fraud\\.engine\\.adapter\\.out\\..*",
                "com\\.druzod\\.fraud\\.engine\\.application\\..*"
        }))
@Import(ApiExceptionHandler.class)
class RuleAdminControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    ManageRulesUseCase manageRulesUseCase;

    private RuleDefinition definition(String ruleId, boolean enabled) {
        return new RuleDefinition(new RuleId(ruleId), 1, enabled, RuleMode.ACTIVE,
                Map.of("maxCount", 5), Instant.parse("2026-12-12T10:00:00Z"), "system");
    }

    @Test
    void listRulesMergesHitStats() throws Exception {
        RuleId id = new RuleId("velocity-count");
        when(manageRulesUseCase.list()).thenReturn(List.of(definition("velocity-count", true)));
        when(manageRulesUseCase.hitStats(Duration.parse("P30D")))
                .thenReturn(Map.of(id, new RuleHitStats(id, 100, 5, 1, 0.05)));

        mockMvc.perform(get("/api/v1/rules"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].ruleId").value("velocity-count"))
                .andExpect(jsonPath("$[0].enabled").value(true))
                .andExpect(jsonPath("$[0].mode").value("ACTIVE"))
                .andExpect(jsonPath("$[0].evaluated").value(100))
                .andExpect(jsonPath("$[0].fireRate").value(0.05));
    }

    @Test
    void listRulesWithoutStatsUsesZeros() throws Exception {
        when(manageRulesUseCase.list()).thenReturn(List.of(definition("blocklist", true)));
        when(manageRulesUseCase.hitStats(any(Duration.class))).thenReturn(Map.of());

        mockMvc.perform(get("/api/v1/rules"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].evaluated").value(0))
                .andExpect(jsonPath("$[0].fireRate").value(0.0));
    }

    @Test
    void updateRuleHappyPathUsesActorApi() throws Exception {
        RuleId id = new RuleId("velocity-count");
        when(manageRulesUseCase.get(id)).thenReturn(Optional.of(definition("velocity-count", true)));
        when(manageRulesUseCase.update(eq(id), eq(false), eq(RuleMode.SHADOW), any(), eq("api")))
                .thenReturn(definition("velocity-count", false));
        when(manageRulesUseCase.hitStats(any(Duration.class))).thenReturn(Map.of());

        String body = """
                {"enabled": false, "mode": "SHADOW", "params": {"maxCount": 9}}
                """;
        mockMvc.perform(put("/api/v1/rules/velocity-count")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ruleId").value("velocity-count"))
                .andExpect(jsonPath("$.enabled").value(false));

        ArgumentCaptor<Map<String, Object>> params = ArgumentCaptor.forClass(Map.class);
        verify(manageRulesUseCase).update(eq(id), eq(false), eq(RuleMode.SHADOW), params.capture(), eq("api"));
        assertThat(params.getValue()).containsEntry("maxCount", 9);
    }

    @Test
    void updateRuleNotFoundReturns404Problem() throws Exception {
        when(manageRulesUseCase.get(any(RuleId.class))).thenReturn(Optional.empty());

        String body = """
                {"enabled": true, "mode": "ACTIVE", "params": {}}
                """;
        mockMvc.perform(put("/api/v1/rules/unknown-rule")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404));
        verify(manageRulesUseCase, never()).update(any(), any(Boolean.class), any(), any(), any());
    }

    @Test
    void updateRuleInvalidModeReturns400Problem() throws Exception {
        String body = """
                {"enabled": true, "mode": "LOUD", "params": {}}
                """;
        mockMvc.perform(put("/api/v1/rules/velocity-count")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors[0].field").value("mode"));
    }

    @Test
    void ruleHitsReturnsSortedStats() throws Exception {
        RuleId a = new RuleId("amount-threshold");
        RuleId b = new RuleId("blocklist");
        when(manageRulesUseCase.hitStats(Duration.parse("P30D"))).thenReturn(Map.of(
                b, new RuleHitStats(b, 10, 1, 0, 0.1),
                a, new RuleHitStats(a, 20, 2, 0, 0.1)));

        mockMvc.perform(get("/api/v1/stats/rule-hits"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].ruleId").value("amount-threshold"))
                .andExpect(jsonPath("$[0].evaluated").value(20))
                .andExpect(jsonPath("$[1].ruleId").value("blocklist"));
    }
}
