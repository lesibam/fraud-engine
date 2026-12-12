package com.druzod.fraud.engine.adapter.in.rest.dto;

import com.druzod.fraud.engine.domain.port.FlagView;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** REST view of a persisted flag, mapped explicitly from domain {@link FlagView}. */
public record FlagResponse(
        UUID flagId,
        String transactionId,
        String customerId,
        String ruleId,
        int ruleVersion,
        String severity,
        int score,
        String reason,
        Map<String, Object> evidence,
        boolean shadow,
        String transactionDecision,
        Instant occurredAt,
        Instant createdAt
) {
    public static FlagResponse from(FlagView view) {
        return new FlagResponse(
                view.flagId(),
                view.transactionId().value().toString(),
                view.customerId().value(),
                view.ruleId().value(),
                view.ruleVersion(),
                view.severity().name(),
                view.score(),
                view.reason(),
                view.evidence(),
                view.shadow(),
                view.transactionDecision().name(),
                view.occurredAt(),
                view.createdAt());
    }
}
