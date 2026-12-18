package com.druzod.fraud.engine.adapter.in.kafka;

import com.druzod.fraud.engine.application.engine.CorrelationContext;
import com.druzod.fraud.engine.application.engine.EvaluationMetricsPort;
import com.druzod.fraud.engine.application.engine.LogSafe;
import com.druzod.fraud.engine.domain.port.AccountFlowPort;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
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
 * Inbound Kafka adapter for account flow events (Phase D), mirroring
 * {@link TransactionEventListener}: explicit String parse, manual DLT routing for
 * invalid payloads (WARN logs only the hashed record key — it is the customerId),
 * manual ack, correlation MDC from headers. Valid events are recorded idempotently
 * via {@link AccountFlowPort}; duplicates ack as no-ops. Infrastructure failures
 * propagate unacknowledged for container retry/seek.
 */
@Component
public class AccountFlowEventListener {

    private static final Logger log = LoggerFactory.getLogger(AccountFlowEventListener.class);

    private final AccountFlowPort accountFlows;
    private final ObjectMapper objectMapper;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final AccountFlowPayloadMapper payloadMapper = new AccountFlowPayloadMapper();
    private final String dltTopic;
    private final EvaluationMetricsPort metrics;

    public AccountFlowEventListener(AccountFlowPort accountFlows,
                                    ObjectMapper objectMapper,
                                    KafkaTemplate<String, String> kafkaTemplate,
                                    @Value("${fraud.kafka.account-flows-topic:fraud.account.flows.v1}")
                                    String inboundTopic,
                                    @Value("${fraud.kafka.dlt-suffix:.dlt}") String dltSuffix,
                                    EvaluationMetricsPort metrics) {
        this.accountFlows = Objects.requireNonNull(accountFlows, "accountFlows");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.kafkaTemplate = Objects.requireNonNull(kafkaTemplate, "kafkaTemplate");
        this.dltTopic = inboundTopic + dltSuffix;
        this.metrics = metrics == null ? EvaluationMetricsPort.noop() : metrics;
    }

    /** Visible for tests / wiring diagnostics. */
    public String dltTopic() {
        return dltTopic;
    }

    @KafkaListener(
            topics = "${fraud.kafka.account-flows-topic:fraud.account.flows.v1}",
            groupId = "${spring.kafka.consumer.group-id:fraud-engine}")
    public void onMessage(ConsumerRecord<String, String> record, Acknowledgment ack) {
        Objects.requireNonNull(record, "record");
        var previousMdc = MDC.getCopyOfContextMap();
        var previous = CorrelationContext.install(header(record, "correlationId"),
                header(record, "traceparent"));
        MDC.put(CorrelationContext.CORRELATION_ID, CorrelationContext.correlationId());
        CorrelationContext.traceId().ifPresent(id -> MDC.put(CorrelationContext.TRACE_ID, id));
        try {
            var flow = payloadMapper.toFlow(parse(record));
            boolean inserted = accountFlows.record(flow);
            metrics.flowEvent(inserted ? "recorded" : "duplicate");
            if (!inserted) {
                log.debug("duplicate account flow {} at {}-{}-{} already recorded, acknowledging",
                        flow.eventId().value(), record.topic(), record.partition(), record.offset());
            }
            acknowledge(ack);
        } catch (InvalidPayloadException e) {
            metrics.flowEvent("invalid");
            routeToDlt(record, e);
            acknowledge(ack);
        } finally {
            CorrelationContext.restore(previous);
            if (previousMdc == null) MDC.clear(); else MDC.setContextMap(previousMdc);
        }
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        var found = record.headers().lastHeader(name);
        if (found == null && "correlationId".equals(name)) {
            found = record.headers().lastHeader("ce-id");
        }
        return found == null ? null : new String(found.value(), java.nio.charset.StandardCharsets.UTF_8);
    }

    private AccountFlowEventPayload parse(ConsumerRecord<String, String> record) {
        var raw = record.value();
        if (raw == null || raw.isBlank()) {
            throw new InvalidPayloadException("payload is null/blank at "
                    + record.topic() + "-" + record.partition() + "@" + record.offset());
        }
        try {
            var payload = objectMapper.readValue(raw, AccountFlowEventPayload.class);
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
        // Record key = customerId: log only its short hash (ADR 0006 / LogSafe).
        log.warn("invalid account flow payload at {} keyHash={} offset={} partition={} -> routing to {} : {}",
                record.topic(), LogSafe.shortHash(record.key()), record.offset(), record.partition(),
                dltTopic, cause.getMessage());
        try {
            var future = kafkaTemplate.send(dltTopic, key, record.value());
            if (future != null) {
                future.get(10, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted publishing invalid account flow payload to " + dltTopic, e);
        } catch (Exception e) {
            throw new IllegalStateException("failed to publish invalid account flow payload to " + dltTopic, e);
        }
    }

    /** customerId when the payload is at least readable, else fall back to the record key. */
    private String dltKey(ConsumerRecord<String, String> record) {
        if (record.value() != null) {
            try {
                var payload = objectMapper.readValue(record.value(), AccountFlowEventPayload.class);
                if (payload != null && payload.customerId() != null && !payload.customerId().isBlank()) {
                    return payload.customerId();
                }
            } catch (RuntimeException ignored) {
                log.debug("DLT key derivation: auth payload unparseable, falling back to record key: {}",
                        ignored.toString());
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
