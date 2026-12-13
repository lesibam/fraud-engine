package com.druzod.fraud.engine.adapter.in.rest;

import com.druzod.fraud.engine.adapter.in.rest.dto.AuthConfigResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Tells the static UI whether authentication is required and where (issuer + public
 * client id for the browser PKCE flow). Public by design — contains no secrets.
 * Under non-secure profiles auth is disabled and the UI behaves as before (dev only).
 */
public class AuthConfigController {

    private static final List<String> SCOPES = List.of("openid", "fraud:read", "fraud:write", "fraud:admin");

    @RestController
    @Profile("secure")
    public static class SecureAuthConfigController {
        private final String issuer;
        private final String clientId;

        public SecureAuthConfigController(
                @Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri:}") String issuer,
                @Value("${fraud.ui.auth.client-id:fraud-ui}") String clientId) {
            this.issuer = issuer;
            this.clientId = clientId;
        }

        @GetMapping("/auth/config")
        public AuthConfigResponse config() {
            return new AuthConfigResponse(true, issuer, clientId, SCOPES);
        }
    }

    @RestController
    @Profile("!secure")
    public static class DisabledAuthConfigController {
        @GetMapping("/auth/config")
        public AuthConfigResponse config() {
            return new AuthConfigResponse(false, "", "", List.of());
        }
    }
}
