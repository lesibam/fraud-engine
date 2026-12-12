package com.druzod.fraud.engine.domain.port;

import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.Decision;
import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.rule.RuleId;

import java.time.Instant;
import java.util.Optional;

/** Keyset pagination query. Offset pagination is forbidden — it drifts and degrades on large tables. */
public record FlagQuery(
        Optional<CustomerId> customerId,
        Optional<RuleId> ruleId,
        Optional<Severity> minSeverity,
        Optional<Decision> decision,
        Optional<Instant> from,
        Optional<Instant> to,
        boolean includeShadow,
        Optional<String> cursor,
        int limit
) {
    public FlagQuery {
        customerId = customerId == null ? Optional.empty() : customerId;
        ruleId = ruleId == null ? Optional.empty() : ruleId;
        minSeverity = minSeverity == null ? Optional.empty() : minSeverity;
        decision = decision == null ? Optional.empty() : decision;
        from = from == null ? Optional.empty() : from;
        to = to == null ? Optional.empty() : to;
        cursor = cursor == null ? Optional.empty() : cursor;
        if (limit < 1) {
            limit = 1;
        }
        if (limit > 200) {
            limit = 200;
        }
    }
}
