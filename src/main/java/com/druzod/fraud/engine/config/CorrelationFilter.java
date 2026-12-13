package com.druzod.fraud.engine.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import com.druzod.fraud.engine.application.engine.CorrelationContext;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * REST correlation filter (observability plan §4A): honours inbound
 * {@code X-Correlation-Id} / W3C {@code traceparent}, generates a correlation id when
 * absent, puts both in MDC for log lines + {@code ApiExceptionHandler}, and echoes them
 * as response headers so callers can join their logs to ours.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        var traceparent = request.getHeader(CorrelationContext.HEADER_TRACEPARENT);
        var previousMdc = MDC.getCopyOfContextMap();
        var previous = CorrelationContext.install(
                request.getHeader(CorrelationContext.HEADER_CORRELATION_ID), traceparent);
        MDC.put(CorrelationContext.CORRELATION_ID, CorrelationContext.correlationId());
        CorrelationContext.traceId().ifPresent(id -> MDC.put(CorrelationContext.TRACE_ID, id));
        try {
            response.setHeader(CorrelationContext.HEADER_CORRELATION_ID,
                    CorrelationContext.correlationId());
            CorrelationContext.traceIdFromTraceparent(traceparent)
                    .ifPresent(traceId -> response.setHeader("X-Trace-Id", traceId));
            filterChain.doFilter(request, response);
        } finally {
            CorrelationContext.restore(previous);
            if (previousMdc == null) MDC.clear(); else MDC.setContextMap(previousMdc);
        }
    }
}
