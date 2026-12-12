package com.druzod.fraud.engine.adapter.in.rest.dto;

import com.druzod.fraud.engine.domain.rule.RuleOutcome;

/** One errored rule inside an {@link EvaluationResponse} (D3: recorded, never fatal). */
public record RuleErrorResponse(String ruleId, int ruleVersion, String message) {
    public static RuleErrorResponse from(RuleOutcome.Errored errored) {
        return new RuleErrorResponse(errored.ruleId().value(), errored.ruleVersion(), errored.message());
    }
}
