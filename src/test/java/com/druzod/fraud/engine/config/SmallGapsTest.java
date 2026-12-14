package com.druzod.fraud.engine.config;

import com.druzod.fraud.engine.application.engine.EvaluationMetricsPort;
import com.druzod.fraud.engine.application.engine.RuleRegistryImpl;
import com.druzod.fraud.engine.config.properties.FraudKafkaProperties;
import com.druzod.fraud.engine.config.properties.MockProducerProperties;
import com.druzod.fraud.engine.domain.port.RuleDefinitionPort;
import com.druzod.fraud.engine.domain.rule.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Covers the three small-gap fixes: registry mismatch reporting, outbox pruning, mock-producer profile. */
class SmallGapsTest {

    private static final Instant T = Instant.parse("2026-12-11T12:00:00Z");

    private FraudRule rule(String id) {
        return new FraudRule() {
            @Override public RuleId id() { return new RuleId(id); }
            @Override public int version() { return 1; }
            @Override public Set<Signal> requiredSignals() { return Set.of(); }
            @Override public RuleOutcome evaluate(RuleContext ctx) {
                return new RuleOutcome.NotFired(id(), 1);
            }
        };
    }

    private RuleDefinition def(String id) {
        return new RuleDefinition(new RuleId(id), 1, true, RuleMode.ACTIVE, Map.of(), T, "test");
    }

    @Test
    void registryReportsDefinitionsWithoutBeansAndBeansWithoutDefinitions() {
        RuleDefinitionPort port = new RuleDefinitionPort() {
            @Override public List<RuleDefinition> loadAll() {
                return List.of(def("known-rule"), def("ghost-rule"));
            }
            @Override public RuleDefinition update(RuleId id, boolean e, RuleMode m, Map<String, Object> p, String a) {
                throw new UnsupportedOperationException();
            }
        };
        var registry = new RuleRegistryImpl(port,
                List.of(rule("known-rule"), rule("undeclared-rule")), EvaluationMetricsPort.noop());
        registry.reload();

        assertEquals(List.of(new RuleId("ghost-rule")), registry.definitionsWithoutBeans());
        assertEquals(List.of(new RuleId("undeclared-rule")), registry.beansWithoutDefinitions());
        // ghost-rule is skipped, undeclared-rule is disabled: only known-rule is active.
        assertEquals(Set.of(new RuleId("known-rule")), registry.snapshot().rulesById().keySet());
    }

    private com.druzod.fraud.engine.config.properties.FraudEngineProperties propsWithRetention(int days) {
        return new com.druzod.fraud.engine.config.properties.FraudEngineProperties(
                new com.druzod.fraud.engine.config.properties.FraudEngineProperties.Decision(30, 70),
                "fail-open",
                new com.druzod.fraud.engine.config.properties.FraudEngineProperties.History(Duration.ofDays(30), 1000),
                new com.druzod.fraud.engine.config.properties.FraudEngineProperties.Registry(Duration.ofSeconds(30)),
                new com.druzod.fraud.engine.config.properties.FraudEngineProperties.Retention(days), null);
    }

    @Test
    void retentionCleanupPrunesProcessedEventsOutboxAndOldTransactions() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.update(anyString())).thenReturn(3);
        // transaction pruning: (sql, days, batch) overload — default mock answer 0 ends the loop after 1 batch
        new RetentionCleanup(jdbc, propsWithRetention(365)).pruneProcessedEvents();
        var inOrder = org.mockito.Mockito.inOrder(jdbc);
        inOrder.verify(jdbc).update(contains("processed_event"));
        inOrder.verify(jdbc).update(contains("flag_outbox"));
        verify(jdbc).update(contains("\"transaction\""), eq(365), eq(1000));
    }

    @Test
    void retentionCleanupSkipsTransactionPruningWhenDisabled() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.update(anyString())).thenReturn(0);
        new RetentionCleanup(jdbc, propsWithRetention(0)).pruneProcessedEvents();
        verify(jdbc, times(2)).update(anyString());
        verify(jdbc, never()).update(contains("\"transaction\""), any(), any());
    }

    @Test
    void mockProducerBuildsPatternsAndTickSends() {
        @SuppressWarnings("unchecked")
        var template = mock(KafkaTemplate.class);
        var props = new MockProducerProperties(true, 5, 20);
        var kafkaProps = new FraudKafkaProperties(
                "fraud.transactions.categorized.v1", "fraud.flags.raised.v1", ".dlt", 6,
                new FraudKafkaProperties.Retry(3, Duration.ofSeconds(1), 2.0));
        var runner = new MockProducerRunner(template, props, kafkaProps);

        var events = runner.buildEvents(60);
        assertEquals(60, events.size());
        // keyed by customerId
        assertTrue(events.stream().allMatch(e -> e[1].contains("\"customerId\":\"" + e[0] + "\"")));
        // blocklisted country present
        assertTrue(events.stream().anyMatch(e -> e[1].contains("\"country\":\"KP\"")));
        // impossible travel: a US event for the travel customer after its ZA leg
        long travelIdx = events.stream()
                .mapToInt(e -> e[0].equals("CUST-MOCK-TRAVEL") ? 1 : 0).sum();
        assertTrue(travelIdx >= 2, "travel pair expected, got " + travelIdx);
        assertTrue(events.stream().anyMatch(e -> e[0].equals("CUST-MOCK-TRAVEL") && e[1].contains("\"country\":\"US\"")));
        // structuring: repeated just-under-threshold amounts for the struct customer
        long struct = events.stream().filter(e -> e[0].equals("CUST-MOCK-STRUCT")).count();
        assertTrue(struct >= 3, "structuring events expected, got " + struct);

        runner.tick();
        verify(template, times(5)).send(eq("fraud.transactions.categorized.v1"), anyString(), anyString());
    }
}
