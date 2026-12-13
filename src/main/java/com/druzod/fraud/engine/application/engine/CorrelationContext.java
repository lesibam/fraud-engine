package com.druzod.fraud.engine.application.engine;

import java.util.Optional;
import java.util.UUID;

/**
 * Correlation propagation holder (observability plan §4A). Pure Java + ThreadLocal so it
 * can live in the application layer without breaking layering (adapters must not import
 * {@code config}); edge adapters/filters mirror these values into SLF4J MDC for logging.
 * Values are identifiers only — never customer payloads (ADR 0006).
 */
public final class CorrelationContext {

    public static final String CORRELATION_ID = "correlationId";
    public static final String TRACE_ID = "traceId";
    public static final String HEADER_CORRELATION_ID = "X-Correlation-Id";
    public static final String HEADER_TRACEPARENT = "traceparent";

    private static final ThreadLocal<String> CORRELATION = new ThreadLocal<>();
    private static final ThreadLocal<String> TRACEPARENT = new ThreadLocal<>();

    /** Previous values, for scoped install/restore around a unit of work. */
    public record Snapshot(String correlationId, String traceparent) {
    }

    private CorrelationContext() {
    }

    /** Normalises a caller-supplied correlation id; generates one when absent/blank/unsafe. */
    public static String resolveCorrelationId(String supplied) {
        if (supplied != null && !supplied.isBlank() && supplied.length() <= 128
                && supplied.chars().allMatch(c -> c >= 0x20 && c != 0x7f)) {
            return supplied.trim();
        }
        return UUID.randomUUID().toString();
    }

    /** Extracts the trace-id (second field) from a W3C traceparent header, when well-formed. */
    public static Optional<String> traceIdFromTraceparent(String traceparent) {
        if (traceparent == null) {
            return Optional.empty();
        }
        var parts = traceparent.trim().split("-");
        if (parts.length >= 2 && parts[1].matches("[0-9a-f]{32}")) {
            return Optional.of(parts[1]);
        }
        return Optional.empty();
    }

    public static String correlationId() {
        var value = CORRELATION.get();
        return value == null || value.isBlank() ? resolveCorrelationId(null) : value;
    }

    public static Optional<String> traceparent() {
        var value = TRACEPARENT.get();
        return value == null || value.isBlank() ? Optional.empty() : Optional.of(value);
    }

    public static Optional<String> traceId() {
        return traceparent().flatMap(CorrelationContext::traceIdFromTraceparent);
    }

    /** Installs correlation values, returning the previous snapshot for restoration. */
    public static Snapshot install(String correlationId, String traceparent) {
        var previous = new Snapshot(CORRELATION.get(), TRACEPARENT.get());
        CORRELATION.set(resolveCorrelationId(correlationId));
        if (traceparent != null && !traceparent.isBlank()) {
            TRACEPARENT.set(traceparent.trim());
        } else {
            TRACEPARENT.remove();
        }
        return previous;
    }

    public static void restore(Snapshot previous) {
        if (previous == null || previous.correlationId() == null) {
            CORRELATION.remove();
        } else {
            CORRELATION.set(previous.correlationId());
        }
        if (previous == null || previous.traceparent() == null) {
            TRACEPARENT.remove();
        } else {
            TRACEPARENT.set(previous.traceparent());
        }
    }

    public static void clear() {
        CORRELATION.remove();
        TRACEPARENT.remove();
    }
}
