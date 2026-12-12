package com.druzod.fraud.engine.adapter.in.rest.dto;

import com.druzod.fraud.engine.domain.port.RuleHitStats;
import com.druzod.fraud.engine.domain.rule.RuleDefinition;

import java.time.Instant;
import java.util.Map;

/**
 * Rule definition merged with hit stats over a window. When no stats exist for the
 * rule in the window, counters are 0 and fireRate is 0.0.
 */
public record RuleResponse(
        String ruleId,
        int version,
        boolean enabled,
        String mode,
        Map<String, Object> params,
        Instant updatedAt,
        String updatedBy,
        double fireRate,
        long evaluated,
        long fired,
        long errored
) {
    public static RuleResponse from(RuleDefinition definition, RuleHitStats stats) {
        return new RuleResponse(
                definition.ruleId().value(),
                definition.version(),
                definition.enabled(),
                definition.mode().name(),
                definition.params(),
                definition.updatedAt(),
                definition.updatedBy(),
                stats == null ? 0.0 : stats.fireRate(),
                stats == null ? 0L : stats.evaluated(),
                stats == null ? 0L : stats.fired(),
                stats == null ? 0L : stats.errored());
    }
}
