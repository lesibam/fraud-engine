package com.druzod.fraud.engine.config;

import com.druzod.fraud.engine.application.engine.AiConfigurationProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Picks up AI configuration changes made by sibling instances (30s poll, mirroring
 * RegistryPoller for rules). API-driven updates on this instance swap immediately.
 */
@Component
public class AiConfigPoller {

    private static final Logger log = LoggerFactory.getLogger(AiConfigPoller.class);

    private final AiConfigurationProvider provider;

    public AiConfigPoller(AiConfigurationProvider provider) {
        this.provider = provider;
    }

    @Scheduled(fixedDelay = 30_000)
    void pollAiConfig() {
        try {
            var before = provider.snapshot().scoringConfigurationVersion();
            provider.reload();
            var after = provider.snapshot().scoringConfigurationVersion();
            if (after != before) {
                log.info("AI configuration reloaded: scoring configuration v{} -> v{}", before, after);
            }
        } catch (RuntimeException e) {
            log.warn("scheduled AI configuration reload failed: {}", e.toString());
        }
    }
}
