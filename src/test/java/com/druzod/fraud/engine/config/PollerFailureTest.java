package com.druzod.fraud.engine.config;

import com.druzod.fraud.engine.application.engine.AiConfigurationProvider;
import com.druzod.fraud.engine.application.engine.RuleRegistry;
import com.druzod.fraud.engine.application.engine.RuleRegistryImpl;
import com.druzod.fraud.engine.domain.model.AiConfigSnapshot;
import com.druzod.fraud.engine.domain.model.RulesetVersion;
import com.druzod.fraud.engine.domain.port.RuleDefinitionPort;
import com.druzod.fraud.engine.domain.rule.FraudRule;
import com.druzod.fraud.engine.domain.rule.RuleContext;
import com.druzod.fraud.engine.domain.rule.RuleId;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;
import com.druzod.fraud.engine.domain.rule.Signal;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * AUD-08: scheduled poller failure paths. A reload failure must be swallowed by the
 * poller (last-good snapshot keeps serving) and a failed {@code reload()} must never
 * swap a partial snapshot.
 */
class PollerFailureTest {

    private static FraudRule stubRule(String id) {
        return new FraudRule() {
            @Override public RuleId id() { return new RuleId(id); }
            @Override public int version() { return 1; }
            @Override public Set<Signal> requiredSignals() { return Set.of(); }
            @Override public RuleOutcome evaluate(RuleContext ctx) { return new RuleOutcome.NotFired(id(), 1); }
        };
    }

    @Test
    void registryPollerSwallowsReloadFailureAndKeepsSnapshot() {
        var port = mock(RuleDefinitionPort.class);
        when(port.loadAll()).thenThrow(new IllegalStateException("db down"));
        var registry = new RuleRegistryImpl(port, List.of(stubRule("r1")), null);
        var before = registry.snapshot();

        var poller = new RegistryPoller(registry);
        assertThatCode(poller::pollRegistry).doesNotThrowAnyException();
        assertThat(registry.snapshot()).isSameAs(before);
    }

    @Test
    void registryReloadFailureAfterSuccessKeepsLastGoodSnapshot() {
        var port = mock(RuleDefinitionPort.class);
        var def = new com.druzod.fraud.engine.domain.rule.RuleDefinition(
                new RuleId("r1"), 1, true, com.druzod.fraud.engine.domain.rule.RuleMode.ACTIVE,
                Map.of(), java.time.Instant.parse("2026-01-01T00:00:00Z"), "test");
        when(port.loadAll()).thenReturn(List.of(def));
        var registry = new RuleRegistryImpl(port, List.of(stubRule("r1")), null);
        registry.reload();
        var good = registry.snapshot();

        when(port.loadAll()).thenThrow(new IllegalStateException("db down"));
        assertThatCode(registry::reload).isInstanceOf(IllegalStateException.class);
        assertThat(registry.snapshot()).isSameAs(good);
        assertThat(registry.snapshot().rulesetVersion()).isEqualTo(good.rulesetVersion());
    }

    @Test
    void aiConfigPollerSwallowsReloadFailure() {
        AiConfigurationProvider provider = new AiConfigurationProvider() {
            @Override public AiConfigSnapshot snapshot() { return AiConfigSnapshot.off(); }
            @Override public AiConfigSnapshot update(AiConfigSnapshot next, String actor) { return next; }
            @Override public void reload() { throw new IllegalStateException("db down"); }
        };
        assertThatCode(new AiConfigPoller(provider)::pollAiConfig).doesNotThrowAnyException();
    }

    @Test
    void registrySnapshotInitialEmptyVersionStable() {
        var registry = new RuleRegistryImpl(mock(RuleDefinitionPort.class), List.of(stubRule("r1")), null);
        assertThat(registry.snapshot().rulesetVersion()).isEqualTo(RulesetVersion.from(List.of()));
    }
}
