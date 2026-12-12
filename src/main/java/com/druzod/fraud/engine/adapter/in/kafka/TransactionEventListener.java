package com.druzod.fraud.engine.adapter.in.kafka;

import com.druzod.fraud.engine.application.usecase.EvaluateTransactionUseCase;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Inbound Kafka adapter for categorized transaction events (dev-guide §5.2/§5.3).
 *
 * <p><b>Ordering:</b> the topic {@code fraud.transactions.categorized.v1} is keyed by
 * {@code customerId}, so all of a customer's transactions land on one partition and a
 * single consumer sees them in order. The velocity/structuring/impossible-travel rules
 * depend on this per-customer ordering — never "optimise" the producer to round-robin.
 *
 * <p><b>Deserialisation:</b> payloads arrive as {@code String}s
 * ({@code StringDeserializer} on both key and value) and are parsed explicitly here with
 * the injected Jackson 3 {@link ObjectMapper} ({@code tools.jackson}; Boot 4.2
 * auto-configuration supplies a {@code JsonMapper} bean). No type-header
 * {@code JsonDeserializer} is used, so malformed-payload handling stays in this code.
 *
 * <p><b>Error handling (manual DLT routing, no extra {@code @Configuration} in this lane):</b>
 * <ul>
 *   <li>{@link InvalidPayloadException} — non-retryable. The raw payload is published to
 *       the dead-letter topic ({@code <inbound-topic>.dlt}, keyed by customerId when
 *       parseable, else the record key), a WARN is logged, and the record is manually
 *       acknowledged so the partition is not stalled. If the DLT publish itself fails,
 *       the exception propagates and the record is <em>not</em> acknowledged.</li>
 *   <li>Any other exception from the use case (database, broker, ...) propagates
 *       unacknowledged: the Spring container retries/seeks according to its error
 *       handler. Phase 3 may refine this with a {@code DefaultErrorHandler} +
 *       exponential backoff (yaml already carries {@code fraud.kafka.retry.*}); it does
 *       not need to change this listener.</li>
 * </ul>
 *
 * <p>Idempotency is <em>not</em> this class's job: duplicate deliveries are passed to the
 * use case, whose database claim (D4) returns {@code ALREADY_PROCESSED}. This listener
 * merely acknowledges and moves on.
 */
@Component
public class TransactionEventListener {

    private static final Logger log = LoggerFactory.getLogger(TransactionEventListener.class);

    private final EvaluateTransactionUseCase useCase;
    private final ObjectMapper objectMapper;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final PayloadMapper payloadMapper;
    private final String dltTopic;

    public TransactionEventListener(EvaluateTransactionUseCase useCase,
                                    ObjectMapper objectMapper,
                                    KafkaTemplate<String, String> kafkaTemplate,
                                    @Value("${fraud.kafka.inbound-topic:fraud.transactions.categorized.v1}")
                                    String inboundTopic,
                                    @Value("${fraud.kafka.dlt-suffix:.dlt}") String dltSuffix) {
        this.useCase = Objects.requireNonNull(useCase, "useCase");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.kafkaTemplate = Objects.requireNonNull(kafkaTemplate, "kafkaTemplate");
        this.payloadMapper = new PayloadMapper();
        this.dltTopic = inboundTopic + dltSuffix;
    }

    /** Visible for tests / Phase-3 wiring diagnostics. */
    public String dltTopic() {
        return dltTopic;
    }

    @KafkaListener(
            topics = "${fraud.kafka.inbound-topic:fraud.transactions.categorized.v1}",
            groupId = "${spring.kafka.consumer.group-id:fraud-engine}")
    public void onMessage(ConsumerRecord<String, String> record, Acknowledgment ack) {
        Objects.requireNonNull(record, "record");
        try {
            var payload = parse(record);
            var command = payloadMapper.toCommand(
                    payload, record.topic(), record.partition(), record.offset());
            var result = useCase.handle(command);
            if (result.isAlreadyProcessed()) {
                log.debug("duplicate event {} at {}-{}-{} already processed, acknowledging",
                        command.eventId().map(e -> e.value().toString()).orElse("?"),
                        record.topic(), record.partition(), record.offset());
            }
            acknowledge(ack);
        } catch (InvalidPayloadException e) {
            routeToDlt(record, e);
            acknowledge(ack);
        }
        // Infrastructure exceptions from useCase.handle propagate here unacknowledged,
        // for container retry/seek (see class Javadoc).
    }

    private TransactionEventPayload parse(ConsumerRecord<String, String> record) {
        var raw = record.value();
        if (raw == null || raw.isBlank()) {
            throw new InvalidPayloadException("payload is null/blank at "
                    + record.topic() + "-" + record.partition() + "@" + record.offset());
        }
        try {
            var payload = objectMapper.readValue(raw, TransactionEventPayload.class);
            if (payload == null) {
                throw new InvalidPayloadException("payload deserialised to null");
            }
            return payload;
        } catch (JacksonException e) {
            throw new InvalidPayloadException("malformed JSON payload: " + e.getOriginalMessage(), e);
        }
    }

    private void routeToDlt(ConsumerRecord<String, String> record, InvalidPayloadException cause) {
        var key = dltKey(record);
        log.warn("invalid payload at {} key={} offset={} partition={} -> routing to {} : {}",
                record.topic(), record.key(), record.offset(), record.partition(),
                dltTopic, cause.getMessage());
        try {
            var future = kafkaTemplate.send(dltTopic, key, record.value());
            if (future != null) {
                future.get(10, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted publishing invalid payload to " + dltTopic, e);
        } catch (Exception e) {
            throw new IllegalStateException("failed to publish invalid payload to " + dltTopic, e);
        }
    }

    /** customerId when the payload is at least readable, else fall back to the record key. */
    private String dltKey(ConsumerRecord<String, String> record) {
        if (record.value() != null) {
            try {
                var payload = objectMapper.readValue(record.value(), TransactionEventPayload.class);
                if (payload != null && payload.customerId() != null && !payload.customerId().isBlank()) {
                    return payload.customerId();
                }
            } catch (RuntimeException ignored) {
                // Unparseable payloads fall through to the record key.
            }
        }
        return record.key();
    }

    private static void acknowledge(Acknowledgment ack) {
        if (ack != null) {
            ack.acknowledge();
        }
    }
}
