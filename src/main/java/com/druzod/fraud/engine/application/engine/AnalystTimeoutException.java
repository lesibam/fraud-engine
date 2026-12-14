package com.druzod.fraud.engine.application.engine;

/**
 * AUD-03: the analyst-assistant provider call exceeded its overall deadline.
 * Mapped to HTTP 503 by the REST layer (provider unavailable/timed out), distinct
 * from other provider failures (502).
 */
public final class AnalystTimeoutException extends IllegalStateException {

    public AnalystTimeoutException(String message) {
        super(message);
    }
}
