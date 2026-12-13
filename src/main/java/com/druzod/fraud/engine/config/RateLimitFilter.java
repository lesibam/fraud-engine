package com.druzod.fraud.engine.config;

import io.github.bucket4j.Bucket;
import io.github.bucket4j.Bandwidth;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-client-IP token-bucket rate limiting for the REST API (P0 hardening).
 * Applies to {@code /api/v1/**}; exceeds -> 429 application/problem+json with Retry-After.
 * Behind a proxy, configure the container's forwarded-headers handling so getRemoteAddr
 * reflects the real client (documented in the production checklist in README).
 * Bucket map entries are evicted opportunistically once the map grows large.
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
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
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
        response.getWriter().write("""
                {"type":"about:blank","title":"Too Many Requests","status":429,"detail":"Rate limit exceeded for this client; retry after 1 second"}
                """.trim());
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
