package com.druzod.fraud.engine.domain.port;

import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.Decision;
import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.model.TransactionId;
import com.druzod.fraud.engine.domain.rule.RuleId;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record FlagView(
        UUID flagId, TransactionId transactionId, CustomerId customerId,
        RuleId ruleId, int ruleVersion, Severity severity, int score,
        String reason, Map<String, Object> evidence, boolean shadow,
        Decision transactionDecision, Instant occurredAt, Instant createdAt
) {
    public FlagView {
        evidence = evidence == null ? Map.of() : Map.copyOf(evidence);
    }
}
