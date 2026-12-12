package com.druzod.fraud.engine.application.usecase;

import com.druzod.fraud.engine.application.dto.AiConfigUpdateCommand;
import com.druzod.fraud.engine.application.engine.AiConfigurationProvider;
import com.druzod.fraud.engine.domain.model.AiConfigSnapshot;

import java.util.Objects;

public final class ManageAiConfigUseCaseImpl implements ManageAiConfigUseCase {

    private final AiConfigurationProvider provider;

    public ManageAiConfigUseCaseImpl(AiConfigurationProvider provider) {
        this.provider = Objects.requireNonNull(provider, "provider");
    }

    @Override
    public AiConfigSnapshot get() {
        return provider.snapshot();
    }

    @Override
    public AiConfigSnapshot update(AiConfigUpdateCommand command) {
        Objects.requireNonNull(command, "command");
        var current = provider.snapshot();
        var next = new AiConfigSnapshot(
                command.mlEnabled() != null ? command.mlEnabled() : current.mlEnabled(),
                command.mlMode() != null ? command.mlMode() : current.mlMode(),
                command.analystEnabled() != null ? command.analystEnabled() : current.analystEnabled(),
                command.anomalyEnabled() != null ? command.anomalyEnabled() : current.anomalyEnabled(),
                command.modelVersion() != null ? command.modelVersion() : current.modelVersion(),
                current.featureSchemaVersion(),
                current.scoringConfigurationVersion(),
                command.minimumConfidence() != null ? command.minimumConfidence() : current.minimumConfidence(),
                command.reviewBandOnly() != null ? command.reviewBandOnly() : current.reviewBandOnly(),
                command.failOpen() != null ? command.failOpen() : current.failOpen());
        // ML mode ACTIVE/SHADOW requires a model to actually be configured.
        if (next.mlEnabled() && next.mlMode() != com.druzod.fraud.engine.domain.model.MlMode.OFF
                && (next.modelVersion() == null || next.modelVersion().isBlank() || next.modelVersion().equals("none"))) {
            throw new IllegalArgumentException(
                    "modelVersion must be set (not 'none') when ML is enabled in SHADOW/ACTIVE mode");
        }
        if (!next.mlEnabled()) {
            next = new AiConfigSnapshot(false, com.druzod.fraud.engine.domain.model.MlMode.OFF,
                    next.analystEnabled(), next.anomalyEnabled(), next.modelVersion(),
                    next.featureSchemaVersion(), next.scoringConfigurationVersion(),
                    next.minimumConfidence(), next.reviewBandOnly(), next.failOpen());
        }
        String actor = command.actor() == null || command.actor().isBlank() ? "system" : command.actor();
        return provider.update(next, actor);
    }
}
