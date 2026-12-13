package com.druzod.fraud.engine.adapter.out.kafka;

import com.druzod.fraud.engine.domain.model.Evaluation;
import com.druzod.fraud.engine.domain.port.FlagPublisherPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Outbound Kafka adapter publishing flag notifications to
 * {@code fraud.flags.raised.v1}, keyed by {@code customerId} (dev-guide §5.2).
 *
 * <p>Called by the application only <em>after commit</em> (see §7): a notification must
 * never be emitted for an evaluation that rolled back. The send is awaited
 * (bounded) so a broker failure surfaces to the caller instead of being silently lost
 * on an ignored future; if it throws, the known post-commit/publish gap applies
 * (ADR 0004, Phase 3).
 *
 * <p>Payload fields: {@code evaluationId}, {@code transactionId}, {@code customerId},
 * {@code decision}, {@code totalScore}, {@code flags[]} (each with {@code ruleId},
 * {@code ruleVersion}, {@code severity}, {@code score}, {@code reason},
 * {@code evidence}, {@code shadow}), {@code rulesetVersion}, {@code evaluatedAt}.
 * Amounts are never involved here, so plain JSON numbers/strings suffice.
 */
@Component
public class FlagEventPublisher implements FlagPublisherPort {

    private static final Logger log = LoggerFactory.getLogger(FlagEventPublisher.class);

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final String topic;

    public FlagEventPublisher(KafkaTemplate<String, String> kafkaTemplate,
                              ObjectMapper objectMapper,
                              @Value("${fraud.kafka.outbound-topic:fraud.flags.raised.v1}") String topic) {
        this.kafkaTemplate = Objects.requireNonNull(kafkaTemplate, "kafkaTemplate");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.topic = Objects.requireNonNull(topic, "topic");
    }

    @Override
    public void publish(Evaluation evaluation) {
        Objects.requireNonNull(evaluation, "evaluation");
        var payload = toPayload(evaluation);
        String json;
        try {
            json = objectMapper.writeValueAsString(payload);
        } catch (RuntimeException e) {
            throw new IllegalStateException("failed to serialise flag event for evaluation "
                    + evaluation.id().value(), e);
        }
        var key = evaluation.customerId().value();
        try {
            // At-least-once outbox delivery: consumers dedupe on the evaluationId —
            // present both as the payload field and as the `idempotency-key` header.
            var builder = org.springframework.messaging.support.MessageBuilder
                    .withPayload(json)
                    .setHeader(org.springframework.kafka.support.KafkaHeaders.TOPIC, topic)
                    .setHeader(org.springframework.kafka.support.KafkaHeaders.KEY, key)
                    .setHeader("idempotency-key",
                            evaluation.id().value().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8))
                    .setHeader("event-type", "fraud.flag.raised.v1")
                    // CloudEvents (structured header mapping) + correlation propagation —
                    // additive headers only; consumers dedupe on ce-id == evaluationId.
                    .setHeader("ce-specversion", "1.0")
                    .setHeader("ce-type", "fraud.flag.raised.v1")
                    .setHeader("ce-source", "/fraud-engine")
                    .setHeader("ce-id", evaluation.id().value().toString())
                    .setHeader("ce-time", evaluation.evaluatedAt().toString())
                    .setHeader("correlationId", com.druzod.fraud.engine.application.engine.CorrelationContext
                            .correlationId().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            com.druzod.fraud.engine.application.engine.CorrelationContext.traceparent()
                    .ifPresent(tp -> builder.setHeader("traceparent",
                            tp.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            var message = builder.build();
            var future = kafkaTemplate.send(message);
            if (future != null) {
                future.get(10, TimeUnit.SECONDS);
            }
            // QA-D9(a): customer id hashed in logs (ADR 0006); the Kafka key itself stays the id.
            log.debug("published flag event evaluation={} customerHash={} flags={} to {}",
                    evaluation.id().value(),
                    com.druzod.fraud.engine.application.engine.LogSafe.shortHash(key),
                    evaluation.flags().size(), topic);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted publishing flag event to " + topic, e);
        } catch (Exception e) {
            throw new IllegalStateException("failed to publish flag event to " + topic, e);
        }
    }

    static Map<String, Object> toPayload(Evaluation evaluation) {
        var flags = new ArrayList<>();
        for (var flag : evaluation.flags()) {
            var f = new LinkedHashMap<String, Object>();
            f.put("ruleId", flag.ruleId().value());
            f.put("ruleVersion", flag.ruleVersion());
            f.put("severity", flag.severity().name());
            f.put("score", flag.score());
            f.put("reason", flag.reason());
            f.put("evidence", flag.evidence());
            f.put("shadow", flag.shadow());
            flags.add(f);
        }
        var payload = new LinkedHashMap<String, Object>();
        payload.put("evaluationId", evaluation.id().value().toString());
        payload.put("transactionId", evaluation.transactionId().value().toString());
        payload.put("customerId", evaluation.customerId().value());
        payload.put("decision", evaluation.decision().name());
        payload.put("totalScore", evaluation.totalScore());
        payload.put("flags", flags);
        payload.put("rulesetVersion", evaluation.rulesetVersion().value());
        payload.put("evaluatedAt", evaluation.evaluatedAt().toString());
        return payload;
    }
}
