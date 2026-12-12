package com.druzod.fraud.engine.adapter.in.rest.dto;

import jakarta.validation.constraints.NotNull;

import java.time.Instant;

/** POST /replay body. {@code dryRun} defaults to false when omitted. */
public record ReplayRequest(
        @NotNull(message = "from is required") Instant from,
        @NotNull(message = "to is required") Instant to,
        Boolean dryRun
) {
}
