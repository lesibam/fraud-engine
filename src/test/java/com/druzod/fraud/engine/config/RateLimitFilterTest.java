package com.druzod.fraud.engine.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import jakarta.servlet.FilterChain;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RateLimitFilterTest {

    @Test
    void limitsPerClientIpWith429ProblemBody() throws Exception {
        var filter = new RateLimitFilter(5);
        var passed = new AtomicInteger();
        FilterChain chain = (req, res) -> passed.incrementAndGet();

        MockHttpServletResponse lastLimited = null;
        for (int i = 0; i < 7; i++) {
            var request = new MockHttpServletRequest("POST", "/api/v1/evaluations");
            request.setRemoteAddr("203.0.113.10");
            var response = new MockHttpServletResponse();
            filter.doFilter(request, response, chain);
            if (response.getStatus() == 429) lastLimited = response;
        }
        assertEquals(5, passed.get());
        assertEquals(429, lastLimited.getStatus());
        assertEquals("1", lastLimited.getHeader("Retry-After"));
        org.junit.jupiter.api.Assertions.assertTrue(
                lastLimited.getContentAsString().contains("Too Many Requests"));
    }

    @Test
    void separateIpsHaveSeparateBucketsAndNonApiPathsPassThrough() throws Exception {
        var filter = new RateLimitFilter(2);
        var passed = new AtomicInteger();
        FilterChain chain = (req, res) -> passed.incrementAndGet();
        for (String ip : new String[]{"198.51.100.1", "198.51.100.2"}) {
            for (int i = 0; i < 2; i++) {
                var request = new MockHttpServletRequest("GET", "/api/v1/flags");
                request.setRemoteAddr(ip);
                filter.doFilter(request, new MockHttpServletResponse(), chain);
            }
        }
        assertEquals(4, passed.get());

        var uiRequest = new MockHttpServletRequest("GET", "/index.html");
        uiRequest.setRemoteAddr("198.51.100.1");
        filter.doFilter(uiRequest, new MockHttpServletResponse(), chain);
        assertEquals(5, passed.get()); // shouldNotFilter -> passes straight through
    }
}
