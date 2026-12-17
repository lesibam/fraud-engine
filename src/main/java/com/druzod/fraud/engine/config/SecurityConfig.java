package com.druzod.fraud.engine.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;

/**
 * Phase-establishment minimal config; refined in Phase 3 (see docs/PLAN.md).
 *
 * <p><b>CSRF (AUD-10):</b> Browser requests use a cookie-backed CSRF token. Bearer-token
 * requests are exempt because their Authorization header is not automatically supplied
 * by a browser in a cross-site request.
 */
@Configuration
@org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
public class SecurityConfig {

    /** QA-D6: security headers on all responses (incl. static UI), overwriting via setHeader. */
    @Bean
    org.springframework.boot.web.servlet.FilterRegistrationBean<SecurityHeadersFilter> securityHeadersFilter() {
        var registration = new org.springframework.boot.web.servlet.FilterRegistrationBean<>(
                new SecurityHeadersFilter());
        registration.setOrder(org.springframework.core.Ordered.LOWEST_PRECEDENCE);
        return registration;
    }

    @Bean
    @Profile("!secure")
    SecurityFilterChain localSecurityFilterChain(HttpSecurity http) throws Exception {
        http.csrf(csrf -> csrf
                        .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                        // SPA cookie pattern: raw X-XSRF-TOKEN header echo (app.js), not XOR-masked
                        // (the default Xor handler rejects the raw cookie value the UI sends).
                        .csrfTokenRequestHandler(new org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler())
                        .requireCsrfProtectionMatcher(SecurityConfig::requiresCsrfProtection))
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a.anyRequest().permitAll());
        return http.build();
    }

    @Bean
    @Profile("secure")
    SecurityFilterChain secureSecurityFilterChain(HttpSecurity http) throws Exception {
        http.csrf(csrf -> csrf
                        .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                        // SPA cookie pattern: raw X-XSRF-TOKEN header echo (app.js), not XOR-masked
                        // (the default Xor handler rejects the raw cookie value the UI sends).
                        .csrfTokenRequestHandler(new org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler())
                        .requireCsrfProtectionMatcher(SecurityConfig::requiresCsrfProtection))
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers("/auth/config").permitAll()
                        .requestMatchers("/actuator/metrics/**", "/actuator/prometheus", "/actuator/info")
                        .hasAuthority("SCOPE_fraud:read")
                        .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/v1/evaluations").hasAuthority("SCOPE_fraud:write")
                        .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/v1/fraud/evaluations/*/outcome").hasAuthority("SCOPE_fraud:write")
                        .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/v1/fraud/evaluations/*/analyst-summary").hasAuthority("SCOPE_fraud:write")
                        .requestMatchers(org.springframework.http.HttpMethod.PUT, "/api/v1/rules/**").hasAuthority("SCOPE_fraud:admin")
                        .requestMatchers(org.springframework.http.HttpMethod.PUT, "/api/v1/admin/ai-config").hasAuthority("SCOPE_fraud:admin")
                        .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/v1/replay").hasAuthority("SCOPE_fraud:admin")
                        .requestMatchers("/api/v1/**").hasAuthority("SCOPE_fraud:read")
                        .anyRequest().permitAll())
                .oauth2ResourceServer(o -> o.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtToken -> {
                    // Authorities = scope-claim authorities (service clients using password grant)
                    // PLUS realm roles named fraud:* mapped to SCOPE_fraud:* — browser users get
                    // their scopes from role membership, never from what they request.
                    var authorities = new java.util.ArrayList<org.springframework.security.core.GrantedAuthority>();
                    new org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter()
                            .convert(jwtToken).forEach(authorities::add);
                    var realmAccess = jwtToken.getClaimAsMap("realm_access");
                    if (realmAccess != null && realmAccess.get("roles") instanceof java.util.Collection<?> roles) {
                        for (Object role : roles) {
                            if (role instanceof String r && r.startsWith("fraud:")) {
                                authorities.add(new org.springframework.security.core.authority.SimpleGrantedAuthority("SCOPE_" + r));
                            }
                        }
                    }
                    return new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(
                            jwtToken, authorities);
                })));
        return http.build();
    }

    static boolean requiresCsrfProtection(jakarta.servlet.http.HttpServletRequest request) {
        String method = request.getMethod();
        boolean stateChanging = !"GET".equalsIgnoreCase(method)
                && !"HEAD".equalsIgnoreCase(method)
                && !"OPTIONS".equalsIgnoreCase(method)
                && !"TRACE".equalsIgnoreCase(method);
        if (!stateChanging) {
            return false;
        }

        String authorization = request.getHeader("Authorization");
        return authorization == null
                || authorization.length() < 7
                || !authorization.regionMatches(true, 0, "Bearer ", 0, 7);
    }
}
