package com.druzod.fraud.engine.adapter.in.rest.dto;

import com.druzod.fraud.engine.domain.model.FraudOutcome;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RecordOutcomeRequest(
        @NotNull FraudOutcome outcome,
        @Size(max = 2000) String reason,
        @Pattern(regexp = "^[A-Z0-9_]{1,30}$", message = "source must be UPPER_SNAKE_CASE, max 30 chars")
        String source
) {
}
