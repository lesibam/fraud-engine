package com.druzod.fraud.engine.adapter.in.rest;

/**
 * REST-layer not-found for a rule id. Thrown by RuleAdminController when the
 * ManageRulesUseCase.get() pre-check is empty, before calling update() — this avoids
 * ambiguity between "unknown rule" (404) and validation failures (400) that an
 * IllegalArgumentException from the port implementation would conflate.
 * Mapped to 404 by {@link ApiExceptionHandler}.
 */
public class RuleNotFoundException extends RuntimeException {
    public RuleNotFoundException(String message) {
        super(message);
    }
}
