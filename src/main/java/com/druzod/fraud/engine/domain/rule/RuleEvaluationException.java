package com.druzod.fraud.engine.domain.rule;

/** Unchecked. Raised on missing/mistyped rule parameters; the engine records it as {@code Errored} (D3). */
public class RuleEvaluationException extends RuntimeException {
    public RuleEvaluationException(String message) {
        super(message);
    }

    public RuleEvaluationException(String message, Throwable cause) {
        super(message, cause);
    }
}
