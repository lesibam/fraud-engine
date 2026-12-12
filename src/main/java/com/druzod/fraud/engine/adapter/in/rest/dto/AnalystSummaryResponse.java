package com.druzod.fraud.engine.adapter.in.rest.dto;

import com.druzod.fraud.engine.domain.model.FraudCaseSummary;
import com.druzod.fraud.engine.domain.model.PersistedAnalystSummary;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record AnalystSummaryResponse(
        UUID id,
        UUID evaluationId,
        String provider,
        String model,
        Instant generatedAt,
        FraudCaseSummary summary
) {
    public static AnalystSummaryResponse from(PersistedAnalystSummary s) {
        return new AnalystSummaryResponse(s.id(), s.evaluationId(), s.provider(), s.model(),
                s.generatedAt(), s.summary());
    }

    public static List<AnalystSummaryResponse> fromAll(List<PersistedAnalystSummary> summaries) {
        return summaries.stream().map(AnalystSummaryResponse::from).toList();
    }
}
