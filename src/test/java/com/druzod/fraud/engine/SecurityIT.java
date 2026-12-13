package com.druzod.fraud.engine;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Instant;
import java.util.Map;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Phase 5 gate #9: under the `secure` profile the OAuth2 resource-server chain rejects
 * anonymous access (401) and enforces scopes — fraud:read reads but cannot write (403),
 * fraud:write passes the filter (then fails validation on an empty body, proving passage).
 * Full boot against Testcontainers; JwtDecoder is mocked so no Keycloak is needed.
 */
@SpringBootTest(properties = {
        "spring.security.oauth2.resourceserver.jwt.issuer-uri=http://localhost:19099/realms/test",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost:19099/jwks",
        "fraud.engine.registry.poll-interval=PT5M"
})
@AutoConfigureMockMvc
@ActiveProfiles("secure")
class SecurityIT {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");
    static final KafkaContainer KAFKA = new KafkaContainer(DockerImageName.parse("apache/kafka:4.0.0"))
            .withEnv("KAFKA_AUTO_CREATE_TOPICS_ENABLE", "true");

    static {
        POSTGRES.start();
        KAFKA.start();
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @MockitoBean JwtDecoder jwtDecoder;

    @Autowired MockMvc mvc;

    private JwtDecoder stubScopes(String scopeClaim) {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .subject("it-user")
                .claim("scope", scopeClaim)
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
        when(jwtDecoder.decode(anyString())).thenReturn(jwt);
        return jwtDecoder;
    }

    private MockHttpServletRequestBuilder bearer(MockHttpServletRequestBuilder builder) {
        return builder.header("Authorization", "Bearer token");
    }

    @Test
    void anonymousIsRejected() throws Exception {
        mvc.perform(get("/api/v1/flags")).andExpect(status().isUnauthorized());
    }

    @Test
    void readScopeCanReadFlags() throws Exception {
        stubScopes("fraud:read");
        mvc.perform(bearer(get("/api/v1/flags"))).andExpect(status().isOk());
    }

    @Test
    void readScopeCannotWriteEvaluations() throws Exception {
        stubScopes("fraud:read");
        mvc.perform(bearer(post("/api/v1/evaluations")
                        .contentType(MediaType.APPLICATION_JSON).content("{}")))
                .andExpect(status().isForbidden());
    }

    @Test
    void authConfigIsPublicAndAdvertisesUiClient() throws Exception {
        mvc.perform(get("/auth/config"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.authEnabled").value(true))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.clientId").value("fraud-ui"));
    }

    @Test
    void anonymousPrometheusIsRejectedButReadScopeCanReadMetrics() throws Exception {
        mvc.perform(get("/actuator/prometheus")).andExpect(status().isUnauthorized());
        stubScopes("fraud:read");
        mvc.perform(bearer(get("/actuator/prometheus"))).andExpect(status().isOk());
    }

    @Test
    void realmRoleReadOnlyCannotWriteButCanRead() throws Exception {
        // Browser users carry authority via realm roles (fraud:read), not self-requested scopes.
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .subject("it-user")
                .claim("realm_access", java.util.Map.of("roles", java.util.List.of("fraud:read")))
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
        when(jwtDecoder.decode(anyString())).thenReturn(jwt);
        mvc.perform(bearer(get("/api/v1/flags"))).andExpect(status().isOk());
        mvc.perform(bearer(post("/api/v1/evaluations")
                        .contentType(MediaType.APPLICATION_JSON).content("{}")))
                .andExpect(status().isForbidden());
    }

    @Test
    void writeScopePassesSecurityFilter() throws Exception {
        stubScopes("fraud:read fraud:write");
        mvc.perform(bearer(post("/api/v1/evaluations")
                        .contentType(MediaType.APPLICATION_JSON).content("{}")))
                .andExpect(status().isBadRequest()); // validation, not 401/403
    }
}
