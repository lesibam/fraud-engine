package com.druzod.fraud.engine.config;

import com.druzod.fraud.engine.adapter.in.kafka.TransactionEventListener;
import com.druzod.fraud.engine.application.engine.CorrelationContext;
import com.druzod.fraud.engine.application.dto.EvaluationResult;
import com.druzod.fraud.engine.application.engine.EvaluationMetricsPort;
import com.druzod.fraud.engine.application.usecase.EvaluateTransactionUseCase;
import jakarta.servlet.FilterChain;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.boot.health.contributor.Status;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ObservabilitySliceTest {

    @Test
    void correlationContextResolvesAndRestores() {
        assertEquals("abc-123", CorrelationContext.resolveCorrelationId("abc-123"));
        assertEquals(36, CorrelationContext.resolveCorrelationId("  ").length());
        assertEquals("0123456789abcdef0123456789abcdef",
                CorrelationContext.traceIdFromTraceparent(
                        "00-0123456789abcdef0123456789abcdef-aaaaaaaaaaaaaaaa-01").orElseThrow());
        assertTrue(CorrelationContext.traceIdFromTraceparent("junk").isEmpty());

        var previous = CorrelationContext.install("corr-1", null);
        assertEquals("corr-1", CorrelationContext.correlationId());
        CorrelationContext.restore(previous);
        assertEquals(36, CorrelationContext.correlationId().length(), "restored to generated fallback");
    }

    @Test
    void correlationFilterHonoursHeadersAndEchoesThem() throws Exception {
        var filter = new CorrelationFilter();
        var request = new MockHttpServletRequest("GET", "/api/v1/flags");
        request.addHeader("X-Correlation-Id", "bank-corr-42");
        request.addHeader("traceparent", "00-0123456789abcdef0123456789abcdef-aaaaaaaaaaaaaaaa-01");
        var response = new MockHttpServletResponse();
        var chain = mock(FilterChain.class);
        filter.doFilter(request, response, chain);
        verify(chain).doFilter(any(), any());
        assertEquals("bank-corr-42", response.getHeader("X-Correlation-Id"));
        assertEquals("0123456789abcdef0123456789abcdef", response.getHeader("X-Trace-Id"));
        assertNull(MDC.get("correlationId"), "MDC must be cleared after the request");
    }

    @Test
    void correlationFilterGeneratesIdWhenAbsent() throws Exception {
        var filter = new CorrelationFilter();
        var response = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest(), response, mock(FilterChain.class));
        assertNotNull(response.getHeader("X-Correlation-Id"));
        assertEquals(36, response.getHeader("X-Correlation-Id").length());
    }

    @Test
    void kafkaListenerPutsHeadersInMdcAndRecordsMetrics() {
        var metrics = mock(EvaluationMetricsPort.class);
        var useCase = mock(EvaluateTransactionUseCase.class);
        var kafkaTemplate = mock(KafkaTemplate.class);
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(null));
        var seenCorrelation = new java.util.concurrent.atomic.AtomicReference<String>();
        when(useCase.handle(any())).thenAnswer(inv -> {
            seenCorrelation.set(MDC.get("correlationId"));
            return EvaluationResult.alreadyProcessed();
        });
        var listener = new TransactionEventListener(useCase, JsonMapper.builder().build(),
                kafkaTemplate, "fraud.transactions.categorized.v1", ".dlt", metrics);
        var json = """
                {"eventId":"0193f2a1-7c4e-7a3b-9f21-1d4c8e6b2a90","schemaVersion":1,\
                "transactionId":"0193f2a1-7c4e-7a3b-9f21-1d4c8e6b2a91","externalId":"TXN-1",\
                "customerId":"CUST-00042","amount":"10.00","currency":"ZAR","merchantId":"MER-1",\
                "merchantCategoryCode":"5812","country":"ZA","channel":"CARD_PRESENT","deviceId":"dev-1",\
                "category":"ENTERTAINMENT","occurredAt":"2026-12-11T18:22:01Z"}""";
        var record = new ConsumerRecord<String, String>(
                "fraud.transactions.categorized.v1", 0, 1L, "CUST-00042", json);
        record.headers().add(new RecordHeader("correlationId", "kafka-corr-7".getBytes(StandardCharsets.UTF_8)));
        listener.onMessage(record, mock(Acknowledgment.class));
        assertEquals("kafka-corr-7", seenCorrelation.get());
        verify(metrics).kafkaEvent("duplicate");
        assertNull(MDC.get("correlationId"));
    }

    @SuppressWarnings("unchecked")
    @Test
    void outboxHealthIndicatorReportsPendingDetail() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForMap(contains("flag_outbox"))).thenReturn(Map.of("pending", 3L, "oldest_age_seconds", 42.0));
        var health = new OutboxHealthIndicator(jdbc).health();
        assertEquals(Status.UP, health.getStatus());
        assertEquals(3L, health.getDetails().get("pending"));
        assertEquals(42L, health.getDetails().get("oldestAgeSeconds"));
    }

    @Test
    void outboxHealthIndicatorDownWhenDbUnreachable() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForMap(anyString())).thenThrow(new RuntimeException("db down"));
        assertEquals(Status.DOWN, new OutboxHealthIndicator(jdbc).health().getStatus());
    }
}
