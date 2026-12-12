package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.model.AiConfigSnapshot;
import com.druzod.fraud.engine.domain.port.AiConfigPort;

import java.util.Objects;

/** Volatile-snapshot provider backed by the versioned AiConfigPort store. */
public final class AiConfigurationProviderImpl implements AiConfigurationProvider {

    private final AiConfigPort port;
    private final AiConfigSnapshot initial;
    private volatile AiConfigSnapshot snapshot;

    public AiConfigurationProviderImpl(AiConfigPort port, AiConfigSnapshot initial) {
        this.port = Objects.requireNonNull(port, "port");
        this.initial = initial == null ? AiConfigSnapshot.off() : initial;
        // Loaded lazily on first snapshot(): the port needs a ready EntityManager/Datasource,
        // which may not be initialized yet when this bean is constructed during wiring.
    }

    @Override
    public synchronized AiConfigSnapshot snapshot() {
        if (snapshot == null) {
            var latest = port.loadLatest();
            // No persisted row yet (version 0) -> deployment-configured initial snapshot.
            snapshot = latest.scoringConfigurationVersion() == 0 ? initial : latest;
        }
        return snapshot;
    }

    @Override
    public synchronized AiConfigSnapshot update(AiConfigSnapshot next, String actor) {
        var stored = port.save(next.withScoringConfigurationVersion(
                snapshot().scoringConfigurationVersion() + 1), actor);
        this.snapshot = stored;
        return stored;
    }

    @Override
    public synchronized void reload() {
        var latest = port.loadLatest();
        if (snapshot == null || latest.scoringConfigurationVersion() != snapshot.scoringConfigurationVersion()) {
            this.snapshot = latest;
        }
    }
}
