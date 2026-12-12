package com.druzod.fraud.engine.application.usecase;

import com.druzod.fraud.engine.application.dto.ReplayResult;

import java.time.Instant;

public interface ReplayEvaluationsUseCase {
    /** Re-evaluate transactions with occurredAt in [from,to] under the CURRENT ruleset. dryRun counts matched only. */
    ReplayResult handle(Instant from, Instant to, boolean dryRun, String actor);
}
