package com.druzod.fraud.engine.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * QA-D6: guarantees the security headers on <em>every</em> response — API, static UI,
 * actuator and error bodies alike. Registered at lowest precedence (after the Spring
 * Security filter chain) and using {@code setHeader} (overwrite, never append), so
 * downstream handlers cannot leave a response without them or duplicate them.
 */
public class SecurityHeadersFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Frame-Options", "DENY");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("Cache-Control", "no-store");
        // AUD-09: strict CSP for the static UI (external scripts/styles only, verified).
        // connect-src must include the IdP origin for the PKCE token exchange — extend
        // for the deployed issuer (local dev Keycloak: localhost:18180).
        response.setHeader("Content-Security-Policy",
                "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:; "
                        + "connect-src 'self' http://localhost:18180 http://127.0.0.1:18180; "
                        + "frame-ancestors 'none'; base-uri 'self'; form-action 'self'");
        filterChain.doFilter(request, response);
    }
}
