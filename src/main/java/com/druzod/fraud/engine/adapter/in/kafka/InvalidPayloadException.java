package com.druzod.fraud.engine.adapter.in.kafka;

/**
 * A non-retryable inbound payload failure: malformed JSON, an unsupported
 * {@code schemaVersion}, a missing field, or a field that fails domain validation
 * (bad enum, amount, country, MCC, timestamp, ...).
 *
 * <p>Retrying can never fix these — the same bytes would fail again — so the listener
 * routes the raw record to the dead-letter topic and acknowledges it instead of
 * letting the container retry. Infrastructure failures raised by the use case are a
 * different category and propagate for container retry.
 */
public class InvalidPayloadException extends RuntimeException {

    public InvalidPayloadException(String message) {
        super(message);
    }

    public InvalidPayloadException(String message, Throwable cause) {
        super(message, cause);
    }
}
