package com.druzod.fraud.engine.adapter.in.kafka;

import com.druzod.fraud.engine.application.engine.EvaluationMetricsPort;
import com.druzod.fraud.engine.domain.model.AuthAttempt;
import com.druzod.fraud.engine.domain.model.AuthEventType;
import com.druzod.fraud.engine.domain.port.AuthAttemptPort;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.Acknowledgment;
import tools.jackson.databind.json.JsonMapper;

import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Phase B1 listener contract: valid recorded, duplicates deduped, invalid → DLT. */
class AuthAttemptEventListenerTest {

    private static final String TOPIC = "fraud.auth.attempts.v1";
    private static final String DLT = TOPIC + ".dlt";
    private static final String VALID = """
            {"eventId":"0193f2a1-7c4e-7a3b-9f21-1d4c8e6b2a90","schemaVersion":1,\
            "customerId":"CUST-00042","type":"LOGIN_FAILED","deviceId":"dev-1",\
            "occurredAt":"2026-12-14T10:00:00Z"}""";

    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
    private final AuthAttemptPort port = mock(AuthAttemptPort.class);
    private final EvaluationMetricsPort metrics = mock(EvaluationMetricsPort.class);
    private final Acknowledgment ack = mock(Acknowledgment.class);
    private AuthAttemptEventListener listener;

    @BeforeEach
    void setUp() {
        when(kafkaTemplate.send(any(String.class), any(String.class), any(String.class)))
                .thenReturn(CompletableFuture.completedFuture(null));
        listener = new AuthAttemptEventListener(port, JsonMapper.builder().build(), kafkaTemplate,
                TOPIC, ".dlt", metrics);
    }

    private ConsumerRecord<String, String> record(String key, String value, long offset) {
        return new ConsumerRecord<>(TOPIC, 1, offset, key, value);
    }

    @Test
    void validEventRecordedAndAcked() {
        when(port.record(any())).thenReturn(true);
        listener.onMessage(record("CUST-00042", VALID, 1L), ack);

        var captor = ArgumentCaptor.forClass(AuthAttempt.class);
        verify(port, times(1)).record(captor.capture());
        assertEquals(AuthEventType.LOGIN_FAILED, captor.getValue().type());
        assertEquals("CUST-00042", captor.getValue().customerId().value());
        verify(metrics, times(1)).authAttempt("recorded");
        verify(ack, times(1)).acknowledge();
        verify(kafkaTemplate, never()).send(any(String.class), any(), any());
    }

    @Test
    void duplicateEventDedupedAndAcked() {
        when(port.record(any())).thenReturn(false); // eventId already present
        listener.onMessage(record("CUST-00042", VALID, 2L), ack);

        verify(metrics, times(1)).authAttempt("duplicate");
        verify(ack, times(1)).acknowledge();
        verify(kafkaTemplate, never()).send(any(String.class), any(), any());
    }

    @Test
    void garbageRoutedToDltKeyedByRecordKey() {
        listener.onMessage(record("CUST-00042", "{not json", 3L), ack);

        verify(kafkaTemplate, times(1)).send(eq(DLT), eq("CUST-00042"), eq("{not json"));
        verify(port, never()).record(any());
        verify(metrics, times(1)).authAttempt("invalid");
        verify(ack, times(1)).acknowledge();
    }

    @Test
    void unknownTypeRoutedToDltKeyedByCustomerIdWhenParseable() {
        String bad = VALID.replace("LOGIN_FAILED", "HACKED");
        listener.onMessage(record("some-key", bad, 4L), ack);

        verify(kafkaTemplate, times(1)).send(eq(DLT), eq("CUST-00042"), eq(bad));
        verify(port, never()).record(any());
        verify(ack, times(1)).acknowledge();
    }

    @Test
    void unsupportedSchemaVersionRoutedToDlt() {
        String v2 = VALID.replace("\"schemaVersion\":1", "\"schemaVersion\":2");
        listener.onMessage(record("CUST-00042", v2, 5L), ack);

        verify(kafkaTemplate, times(1)).send(eq(DLT), eq("CUST-00042"), eq(v2));
        verify(port, never()).record(any());
        assertTrue(listener.dltTopic().equals(DLT));
    }
}
