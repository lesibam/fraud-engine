package com.druzod.fraud.engine.adapter.in.rest.dto;

import com.druzod.fraud.engine.domain.port.RuleHitStats;

/** Per-rule hit statistics for GET /stats/rule-hits. */
public record RuleHitStatsResponse(String ruleId, long evaluated, long fired, long errored, double fireRate) {
    public static RuleHitStatsResponse from(RuleHitStats stats) {
        return new RuleHitStatsResponse(stats.ruleId().value(), stats.evaluated(),
                stats.fired(), stats.errored(), stats.fireRate());
    }
}
