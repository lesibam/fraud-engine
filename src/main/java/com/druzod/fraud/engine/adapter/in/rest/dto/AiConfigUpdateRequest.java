package com.druzod.fraud.engine.adapter.in.rest.dto;

import com.druzod.fraud.engine.domain.model.MlMode;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;

/** Partial update: null fields keep the current value. Rollback = resend the previous snapshot's values. */
public record AiConfigUpdateRequest(
        Boolean mlEnabled,
        MlMode mlMode,
        Boolean analystEnabled,
        Boolean anomalyEnabled,
        @Size(max = 64) String modelVersion,
        @DecimalMin("0.0") @DecimalMax("1.0") Double minimumConfidence,
        Boolean reviewBandOnly,
        Boolean failOpen
) {
}
