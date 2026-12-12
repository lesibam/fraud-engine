package com.druzod.fraud.engine.adapter.in.rest;

import com.druzod.fraud.engine.application.dto.ReplayResult;
import com.druzod.fraud.engine.application.usecase.ReplayEvaluationsUseCase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@org.springframework.test.context.ContextConfiguration(classes = {ReplayController.class, ApiExceptionHandler.class})
@WebMvcTest(controllers = ReplayController.class, excludeFilters = @org.springframework.context.annotation.ComponentScan.Filter(
        type = org.springframework.context.annotation.FilterType.REGEX,
        pattern = {
                "com\\.druzod\\.fraud\\.engine\\.config\\..*",
                "com\\.druzod\\.fraud\\.engine\\.adapter\\.in\\.kafka\\..*",
                "com\\.druzod\\.fraud\\.engine\\.adapter\\.in\\.ui\\..*",
                "com\\.druzod\\.fraud\\.engine\\.adapter\\.out\\..*",
                "com\\.druzod\\.fraud\\.engine\\.application\\..*"
        }))
@Import(ApiExceptionHandler.class)
class ReplayControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    ReplayEvaluationsUseCase replayEvaluationsUseCase;

    @Test
    void replayHappyPathReturns200WithCounts() throws Exception {
        when(replayEvaluationsUseCase.handle(
                eq(Instant.parse("2026-12-01T00:00:00Z")),
                eq(Instant.parse("2026-12-12T00:00:00Z")),
                eq(true), eq("api")))
                .thenReturn(new ReplayResult(42, 0, 0, true));

        String body = """
                {"from": "2026-12-01T00:00:00Z", "to": "2026-12-12T00:00:00Z", "dryRun": true}
                """;
        mockMvc.perform(post("/api/v1/replay")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matched").value(42))
                .andExpect(jsonPath("$.dryRun").value(true));
        verify(replayEvaluationsUseCase).handle(
                Instant.parse("2026-12-01T00:00:00Z"), Instant.parse("2026-12-12T00:00:00Z"), true, "api");
    }

    @Test
    void replayFromAfterToReturns400Problem() throws Exception {
        String body = """
                {"from": "2026-12-12T00:00:00Z", "to": "2026-12-01T00:00:00Z"}
                """;
        mockMvc.perform(post("/api/v1/replay")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void replayMissingFromReturns400Problem() throws Exception {
        String body = """
                {"to": "2026-12-01T00:00:00Z"}
                """;
        mockMvc.perform(post("/api/v1/replay")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("from"));
    }
}
