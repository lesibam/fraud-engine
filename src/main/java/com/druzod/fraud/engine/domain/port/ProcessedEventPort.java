package com.druzod.fraud.engine.domain.port;

import com.druzod.fraud.engine.domain.model.EventId;

/**
 * Idempotency ledger port (D4). Idempotency is enforced in the database, never in memory.
 */
public interface ProcessedEventPort {
    /** @return true if this call claimed the event, false if already processed. Must be atomic (single INSERT ... ON CONFLICT DO NOTHING on the PK). */
    boolean claim(EventId eventId, String topic, int partition, long offset);
}
