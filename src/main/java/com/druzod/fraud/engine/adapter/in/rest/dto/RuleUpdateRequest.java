package com.druzod.fraud.engine.adapter.in.rest.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.Map;

/**
 * PUT /rules/{ruleId} body. {@code mode} is a String validated to ACTIVE|SHADOW and
 * converted to the domain enum by the controller, so no domain type is bound from HTTP.
 * {@code params} may be omitted/null, meaning "no params" (empty map) — callers that
 * only toggle enabled/mode should pass current params or accept them being cleared;
 * the use case/port applies the map as given.
 */
public record RuleUpdateRequest(
        @NotNull(message = "enabled is required") Boolean enabled,

        @NotNull(message = "mode is required")
        @Pattern(regexp = "ACTIVE|SHADOW", message = "mode must be ACTIVE or SHADOW")
        String mode,

        Map<String, Object> params
) {
}
