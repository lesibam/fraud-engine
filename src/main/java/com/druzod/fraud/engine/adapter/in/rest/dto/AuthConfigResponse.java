package com.druzod.fraud.engine.adapter.in.rest.dto;

import java.util.List;

/** Public auth discovery for the operator UI (no secrets; safe to fetch unauthenticated). */
public record AuthConfigResponse(
        boolean authEnabled,
        String issuer,
        String clientId,
        List<String> scopes
) {
}
