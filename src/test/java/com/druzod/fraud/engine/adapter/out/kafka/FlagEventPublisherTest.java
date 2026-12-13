package com.druzod.fraud.engine.adapter.out.kafka;

import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.Decision;
import com.druzod.fraud.engine.domain.model.Evaluation;
import com.druzod.fraud.engine.domain.model.EvaluationId;
import com.druzod.fraud.engine.domain.model.FraudFlag;
import com.druzod.fraud.engine.domain.model.RulesetVersion;
import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.model.TransactionId;
import com.druzod.fraud.engine.domain.rule.RuleId;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FlagEventPublisherTest {

    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
    private FlagEventPublisher publisher;
    private final JsonMapper mapper = JsonMapper.builder().build();

    @BeforeEach
    void setUp() {
        when(kafkaTemplate.send(any(org.springframework.messaging.Message.class)))
                .thenReturn(CompletableFuture.completedFuture(null));
        publisher = new FlagEventPublisher(kafkaTemplate, mapper, "fraud.flags.raised.v1");
    }

    private Evaluation sampleEvaluation() {
        var flag = new FraudFlag(new RuleId("velocity-count"), 1, Severity.MEDIUM, 25,
                "7 transactions in PT10M, limit is 5",
                Map.of("count", 7, "max_count", 5, "window", "PT10M"), false);
        return new Evaluation(
                new EvaluationId(UUID.fromString("0193f2a1-7c4e-7a3b-9f21-1d4c8e6b2a92")),
                TransactionId.of("0193f2a1-7c4e-7a3b-9f21-1d4c8e6b2a91"),
                new CustomerId("CUST-00042"),
                new RulesetVersion("abc123"),
                Decision.REVIEW, 45,
                List.of(flag),
                List.of(new RuleOutcome.Errored(new RuleId("amount-threshold"), 2, "boom")),
                Instant.parse("2026-12-11T18:22:02Z"), 3L);
    }

    @Test
    void publishesJsonKeyedByCustomerIdWithRequiredFields() throws Exception {
        publisher.publish(sampleEvaluation());

        var message = ArgumentCaptor.forClass(org.springframework.messaging.Message.class);
        verify(kafkaTemplate).send(message.capture());

        assertEquals("fraud.flags.raised.v1",
                message.getValue().getHeaders().get(org.springframework.kafka.support.KafkaHeaders.TOPIC));
        assertEquals("CUST-00042",
                message.getValue().getHeaders().get(org.springframework.kafka.support.KafkaHeaders.KEY));
        // At-least-once dedupe contract: evaluationId is the idempotency key.
        var idem = (byte[]) message.getValue().getHeaders().get("idempotency-key");
        assertEquals("0193f2a1-7c4e-7a3b-9f21-1d4c8e6b2a92", new String(idem, java.nio.charset.StandardCharsets.UTF_8));
        assertEquals("fraud.flag.raised.v1", message.getValue().getHeaders().get("event-type"));
        // CloudEvents + correlation propagation (observability plan §4A/§4D)
        assertEquals("1.0", message.getValue().getHeaders().get("ce-specversion"));
        assertEquals("fraud.flag.raised.v1", message.getValue().getHeaders().get("ce-type"));
        assertEquals("/fraud-engine", message.getValue().getHeaders().get("ce-source"));
        assertEquals("0193f2a1-7c4e-7a3b-9f21-1d4c8e6b2a92", message.getValue().getHeaders().get("ce-id"));
        var corr = (byte[]) message.getValue().getHeaders().get("correlationId");
        assertTrue(corr != null && corr.length > 0);

        var node = mapper.readTree((String) message.getValue().getPayload());
        assertEquals("0193f2a1-7c4e-7a3b-9f21-1d4c8e6b2a92", node.get("evaluationId").stringValue());
        assertEquals("0193f2a1-7c4e-7a3b-9f21-1d4c8e6b2a91", node.get("transactionId").stringValue());
        assertEquals("CUST-00042", node.get("customerId").stringValue());
        assertEquals("REVIEW", node.get("decision").stringValue());
        assertEquals(45, node.get("totalScore").intValue());
        assertEquals("abc123", node.get("rulesetVersion").stringValue());
        assertEquals("2026-12-11T18:22:02Z", node.get("evaluatedAt").stringValue());

        var flags = node.get("flags");
        assertEquals(1, flags.size());
        var f = flags.get(0);
        assertEquals("velocity-count", f.get("ruleId").stringValue());
        assertEquals(1, f.get("ruleVersion").intValue());
        assertEquals("MEDIUM", f.get("severity").stringValue());
        assertEquals(25, f.get("score").intValue());
        assertTrue(f.get("reason").stringValue().contains("7 transactions"));
        assertEquals(7, f.get("evidence").get("count").intValue());
        assertEquals(false, f.get("shadow").booleanValue());
    }

    @Test
    void publishFailureSurfacesToCaller() {
        when(kafkaTemplate.send(any(org.springframework.messaging.Message.class)))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("broker down")));
        var ex = assertThrows(IllegalStateException.class, () -> publisher.publish(sampleEvaluation()));
        assertTrue(ex.getMessage().contains("fraud.flags.raised.v1"));
        verify(kafkaTemplate).send(any(org.springframework.messaging.Message.class));
    }
}
