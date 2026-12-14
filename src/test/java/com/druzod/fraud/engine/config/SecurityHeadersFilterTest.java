package com.druzod.fraud.engine.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

/** QA-D6: every response carries the four security headers exactly once (overwrite). */
class SecurityHeadersFilterTest {

    @Test
    void setsAllHeadersOverwritingExistingValues() throws Exception {
        var response = new MockHttpServletResponse();
        response.setHeader("X-Frame-Options", "SAMEORIGIN"); // pre-existing weaker value
        response.addHeader("Cache-Control", "max-age=3600");

        new SecurityHeadersFilter().doFilter(new MockHttpServletRequest("GET", "/"),
                response, (req, res) -> { });

        assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(response.getHeaders("X-Frame-Options")).containsExactly("DENY");
        assertThat(response.getHeader("Referrer-Policy")).isEqualTo("no-referrer");
        assertThat(response.getHeaders("Cache-Control")).containsExactly("no-store");
        // AUD-09: CSP present and strict (self-only scripts/styles, IdP connect allowed).
        assertThat(response.getHeader("Content-Security-Policy"))
                .contains("default-src 'self'").contains("script-src 'self'")
                .contains("frame-ancestors 'none'");
    }
}
