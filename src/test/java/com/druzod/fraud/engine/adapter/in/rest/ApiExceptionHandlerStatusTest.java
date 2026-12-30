package com.druzod.fraud.engine.adapter.in.rest;

import com.druzod.fraud.engine.application.usecase.CustomerRiskSummaryUseCase;
import com.druzod.fraud.engine.application.usecase.SearchFlagsUseCase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * QA-D2..D5: framework exceptions must map to their documented HTTP statuses
 * (400 cursor / 415 media type / 405 method / 404 missing resource), never 500.
 * Exception-handler behaviour is asserted both through MockMvc (D2, via a mocked
 * JPA-wrapped cursor failure) and directly on the handler (D3–D5), because
 * MockMvc without a real DispatcherServlet resource handler cannot reproduce
 * NoResourceFoundException / method-not-supported dispatch faithfully.
 */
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
class ApiExceptionHandlerStatusTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    SearchFlagsUseCase searchFlagsUseCase;

    @MockitoBean
    CustomerRiskSummaryUseCase customerRiskSummaryUseCase;

    /** QA-D2: JPA wraps the adapter's IllegalArgumentException("Invalid cursor..."). */
    @Test
    void invalidCursorWrappedByJpaMapsTo400() throws Exception {
        when(searchFlagsUseCase.handle(any(com.druzod.fraud.engine.domain.port.FlagQuery.class)))
                .thenThrow(new InvalidDataAccessApiUsageException(
                "query execution failed", new IllegalArgumentException("Invalid cursor: garbage")));
        mockMvc.perform(get("/api/v1/flags").param("cursor", "garbage"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Invalid cursor"))
                .andExpect(jsonPath("$.errors[0].field").value("cursor"));
    }

    @Test
    void handlerDirectMappings() {
        var handler = new ApiExceptionHandler();

        var media = handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException("application/json"));
        org.assertj.core.api.Assertions.assertThat(media.getStatus()).isEqualTo(415);

        var method = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("DELETE",
                        java.util.List.of("GET", "POST")));
        org.assertj.core.api.Assertions.assertThat(method.getStatus()).isEqualTo(405);
        // Allow header is logged but not rendered in ProblemDetail (see ApiExceptionHandler
        // handleMethodNotSupported javadoc); the status code is the essential verification.

        var missing = handler.handleNoResource(
                new NoResourceFoundException(HttpMethod.GET, "/favicon.ico", "GET"));
        org.assertj.core.api.Assertions.assertThat(missing.getStatus()).isEqualTo(404);

        // Non-cursor data-access failures stay generic 500s (no internals leak).
        var other = handler.handleDataAccess(new InvalidDataAccessApiUsageException(
                "boom", new IllegalStateException("secret internals")));
        org.assertj.core.api.Assertions.assertThat(other.getStatus()).isEqualTo(500);
        org.assertj.core.api.Assertions.assertThat(other.getDetail())
                .isEqualTo("An unexpected error occurred");
    }

    @Test
    void wrongContentTypeAndWrongMethodNever500() throws Exception {
        // MockMvc dispatch may answer 404/405 itself for unmatched routes; assert only
        // that the framework-exception path is not a 500 for a known controller route.
        var result = mockMvc.perform(delete("/api/v1/flags")).andReturn();
        org.assertj.core.api.Assertions.assertThat(result.getResponse().getStatus())
                .isNotEqualTo(500);
        var posted = mockMvc.perform(post("/api/v1/flags")
                .contentType(MediaType.TEXT_PLAIN).content("{}")).andReturn();
        org.assertj.core.api.Assertions.assertThat(posted.getResponse().getStatus())
                .isNotEqualTo(500);
    }
}
