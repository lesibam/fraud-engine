package com.druzod.fraud.engine.domain.port;

import com.druzod.fraud.engine.domain.model.AuthAttempt;
import com.druzod.fraud.engine.domain.model.CustomerId;

import java.time.Instant;
import java.util.List;

/** Persistence port for auth/attempt events (Phase B1). Implementations live in adapter.out.persistence. */
public interface AuthAttemptPort {

    /**
     * Records an attempt atomically on {@code eventId} (INSERT … ON CONFLICT DO NOTHING).
     *
     * @return true if inserted, false if this eventId was already recorded (duplicate delivery)
     */
    boolean record(AuthAttempt attempt);

    /**
     * Attempts for a customer with {@code fromInclusive <= occurredAt <= toInclusive},
     * ascending chronological order, newest {@code limit} kept when over the cap.
     */
    List<AuthAttempt> findByCustomerBetween(CustomerId customerId, Instant fromInclusive,
                                            Instant toInclusive, int limit);
}
