package com.druzod.fraud.engine.config;

import com.druzod.fraud.engine.application.engine.RuleRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Polls (default 30s, {@code fraud.engine.registry.poll-interval}) so a sibling instance's
 * rule change propagates. @Scheduled methods must be no-arg; the registry arrives via constructor.
 */
@Component
public class RegistryPoller {

    private static final Logger log = LoggerFactory.getLogger(RegistryPoller.class);

    private final RuleRegistry registry;

    // Last mismatch sets seen, so warnings fire on change only (not every poll).
    private java.util.List<com.druzod.fraud.engine.domain.rule.RuleId> lastMissingBeans = java.util.List.of();
    private java.util.List<com.druzod.fraud.engine.domain.rule.RuleId> lastMissingDefinitions = java.util.List.of();

    public RegistryPoller(RuleRegistry registry) {
        this.registry = registry;
    }

    @Scheduled(fixedDelayString = "#{T(java.time.Duration).parse('${fraud.engine.registry.poll-interval:PT30S}').toMillis()}")
    void pollRegistry() {
        try {
            var before = registry.snapshot().rulesetVersion();
            registry.reload();
            var after = registry.snapshot().rulesetVersion();
            if (!before.equals(after)) {
                log.info("rule registry reloaded: ruleset {} -> {}", before.value(), after.value());
            }
            warnOnMismatchChanges();
        } catch (RuntimeException e) {
            log.warn("scheduled rule registry reload failed: {}", e.toString());
        }
    }

    private void warnOnMismatchChanges() {
        var missingBeans = registry.definitionsWithoutBeans();
        if (!missingBeans.equals(lastMissingBeans)) {
            if (!missingBeans.isEmpty()) {
                log.warn("rule definitions without a matching FraudRule bean (skipped in evaluation): {}",
                        missingBeans);
            }
            lastMissingBeans = java.util.List.copyOf(missingBeans);
        }
        var missingDefinitions = registry.beansWithoutDefinitions();
        if (!missingDefinitions.equals(lastMissingDefinitions)) {
            if (!missingDefinitions.isEmpty()) {
                log.warn("FraudRule beans without a rule_definition row (disabled by default): {}",
                        missingDefinitions);
            }
            lastMissingDefinitions = java.util.List.copyOf(missingDefinitions);
        }
    }
}
