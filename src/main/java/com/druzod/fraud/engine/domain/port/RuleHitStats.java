package com.druzod.fraud.engine.domain.port;

import com.druzod.fraud.engine.domain.rule.RuleId;

public record RuleHitStats(RuleId ruleId, long evaluated, long fired, long errored, double fireRate) {
}
