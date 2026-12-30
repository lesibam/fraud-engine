package com.druzod.fraud.engine.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jetbrains.annotations.NotNull;
import org.springframework.web.filter.OncePerRequestFilter;

import io.github.bucket4j.Bucket;
import io.github.bucket4j.Bandwidth;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.MDC;

/**
 * Per-client-IP token-bucket rate limiting for the REST API (P0 hardening).
 * Applies to {@code /api/v1/**}; exceeds -> 429 {@code application/problem+json}
 * with {@link com.druzod.fraud.engine.adapter.in.rest.ErrorCodes#RATE_LIMIT_EXCEEDED} and the request's {@code correlationId}.
 * Behind a proxy, configure the container's forwarded-headers handling so
 * getRemoteAddr reflects the real client (documented in the production checklist
 * in README). Bucket map entries are evicted opportunistically once the map grows large.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private final long capacity;
    private final long refillPerSecond;
    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();
    private final Map<String, Long> lastSeenMillis = new ConcurrentHashMap<>();

    public RateLimitFilter(long requestsPerSecond) {
        this.capacity = Math.max(1, requestsPerSecond);
        this.refillPerSecond = Math.max(1, requestsPerSecond);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/v1/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, @NotNull HttpServletResponse response, @NotNull FilterChain chain)
            throws ServletException, IOException {
        String client = request.getRemoteAddr();
        var bucket = buckets.computeIfAbsent(client, k -> Bucket.builder()
                .addLimit(Bandwidth.builder()
                        .capacity(capacity)
                        .refillGreedy(refillPerSecond, Duration.ofSeconds(1))
                        .build())
                .build());
        lastSeenMillis.put(client, System.currentTimeMillis());
        evictStaleIfLarge();

        if (bucket.tryConsume(1)) {
            chain.doFilter(request, response);
            return;
        }

        response.setStatus(429);
        response.setHeader("Retry-After", "1");
        response.setContentType("application/problem+json");

        // correlationId from MDC (set by CorrelationFilter before the controller);
        // fall back to the client IP address when no request context is available.
        String correlationId = MDC.get("correlationId");
        if (correlationId == null || correlationId.isBlank()) correlationId = client;

        // Build a minimal RFC 9457 problem+json response with stable error code
        // and the correlationId, so API consumers can trace the throttled request.
        String detail = "Rate limit exceeded for this client; retry after 1 second";
        String problemJson = "{\"type\":\"https://api.example.com/problems/rate-limited\",\"title\":\"Too Many Requests\",\"status\":429,\"detail\":\"%s\",\"instance\":\"%s\",\"code\":\"RATE_LIMIT_EXCEEDED\",\"correlationId\":\"%s\"}".formatted(escapeJson(detail), escapeJson(request.getRequestURI()), correlationId);
        response.getWriter().write(problemJson);
    }

    /** Very simple JSON-string escaper for the limited set of characters we
     *  actually encounter in this codebase (no uncontrolled user input). */
    private static String escapeJson(String s) {
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }

    private void evictStaleIfLarge() {
        if (buckets.size() < 10_000) return;
        long cutoff = System.currentTimeMillis() - Duration.ofMinutes(10).toMillis();
        lastSeenMillis.forEach((client, seen) -> {
            if (seen < cutoff) {
                buckets.remove(client);
                lastSeenMillis.remove(client);
            }
        });
    }
}