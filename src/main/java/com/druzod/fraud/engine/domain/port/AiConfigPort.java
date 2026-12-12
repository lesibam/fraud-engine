package com.druzod.fraud.engine.domain.port;

import com.druzod.fraud.engine.domain.model.AiConfigSnapshot;

/** Versioned runtime AI configuration store. Implementations append a new row per change (audit + rollback source). */
public interface AiConfigPort {
    /** Latest persisted snapshot, or {@link AiConfigSnapshot#off()} when nothing was ever persisted. */
    AiConfigSnapshot loadLatest();

    /** Persists {@code next} as the new current configuration (actor recorded) and returns the stored snapshot. */
    AiConfigSnapshot save(AiConfigSnapshot next, String actor);
}
