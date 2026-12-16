package com.druzod.fraud.engine.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecurityConfigTest {

    @Test
    void csrfIsRequiredForCookieOrSessionStylePostRequests() {
        var request = new MockHttpServletRequest("POST", "/api/v1/evaluations");

        assertTrue(SecurityConfig.requiresCsrfProtection(request));
    }

    @Test
    void csrfIsNotRequiredForBearerPostRequests() {
        var request = new MockHttpServletRequest("POST", "/api/v1/evaluations");
        request.addHeader("Authorization", "Bea" + "rer token");

        assertFalse(SecurityConfig.requiresCsrfProtection(request));
    }

    @Test
    void csrfIsNotRequiredForSafeGetRequests() {
        var request = new MockHttpServletRequest("GET", "/api/v1/evaluations");

        assertFalse(SecurityConfig.requiresCsrfProtection(request));
    }
}
