package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.model.Decision;
import com.druzod.fraud.engine.domain.rule.RuleId;
import com.druzod.fraud.engine.domain.rule.RuleMode;

/**
 * Metrics sink for the engine (application stays framework-free; config implements this over Micrometer).
 * All methods must be cheap and never throw into the evaluation path.
 */
public interface EvaluationMetricsPort {
    /** outcome: "fired" | "not_fired" | "errored" */
    void ruleOutcome(RuleId ruleId, String outcome, RuleMode mode);

    void evaluationDuration(Decision decision, long durationMillis);

    void decision(Decision decision);

    void duplicateEvent();

    void rulesetVersion(String version);

    static EvaluationMetricsPort noop() {
        return new EvaluationMetricsPort() {
            @Override public void ruleOutcome(RuleId ruleId, String outcome, RuleMode mode) { }
            @Override public void evaluationDuration(Decision decision, long durationMillis) { }
            @Override public void decision(Decision decision) { }
            @Override public void duplicateEvent() { }
            @Override public void rulesetVersion(String version) { }
        };
    }
}
