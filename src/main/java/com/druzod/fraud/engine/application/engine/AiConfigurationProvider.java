package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.model.AiConfigSnapshot;

/**
 * Source of the consistent AI configuration snapshot used by evaluations.
 * Implementations swap snapshots atomically: an in-flight evaluation always sees
 * exactly one snapshot (never a partially updated configuration).
 */
public interface AiConfigurationProvider {
    AiConfigSnapshot snapshot();

    /** Persists {@code next} (assigning the next scoringConfigurationVersion) and swaps it in atomically. */
    AiConfigSnapshot update(AiConfigSnapshot next, String actor);

    /** Re-reads the persisted snapshot (sibling-instance changes propagate via the config-layer poller). */
    void reload();
}
