package com.druzod.fraud.engine.adapter.in.kafka;

import com.druzod.fraud.engine.application.dto.EvaluationResult;
import com.druzod.fraud.engine.application.usecase.EvaluateTransactionUseCase;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.Acknowledgment;
import tools.jackson.databind.json.JsonMapper;

import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TransactionEventListenerTest {

    private static final String TOPIC = "fraud.transactions.categorized.v1";
    private static final String DLT = TOPIC + ".dlt";

    private static final String VALID_JSON = """
            {"eventId":"0193f2a1-7c4e-7a3b-9f21-1d4c8e6b2a90","schemaVersion":1,\
            "transactionId":"0193f2a1-7c4e-7a3b-9f21-1d4c8e6b2a91","externalId":"TXN-1",\
            "customerId":"CUST-00042","amount":"18450.0000","currency":"ZAR","merchantId":"MER-9981",\
            "merchantCategoryCode":"5812","country":"ZA","channel":"CARD_NOT_PRESENT","deviceId":"dev-1",\
            "category":"ENTERTAINMENT","occurredAt":"2026-12-11T18:22:01Z"}""";

    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
    private final EvaluateTransactionUseCase useCase = mock(EvaluateTransactionUseCase.class);
    private final Acknowledgment ack = mock(Acknowledgment.class);
    private TransactionEventListener listener;

    @BeforeEach
    void setUp() {
        when(kafkaTemplate.send(any(String.class), any(String.class), any(String.class)))
                .thenReturn(CompletableFuture.completedFuture(null));
        listener = new TransactionEventListener(
                useCase, JsonMapper.builder().build(), kafkaTemplate, TOPIC, ".dlt");
    }

    private ConsumerRecord<String, String> record(String key, String value, long offset) {
        return new ConsumerRecord<>(TOPIC, 2, offset, key, value);
    }

    @Test
    void dltTopicDerivedFromInboundAndSuffix() {
        assertEquals(DLT, listener.dltTopic());
    }

    @Test
    void validEventCallsUseCaseAndAcknowledges() {
        when(useCase.handle(any())).thenReturn(EvaluationResult.alreadyProcessed());

        listener.onMessage(record("CUST-00042", VALID_JSON, 7L), ack);

        var captor = ArgumentCaptor.forClass(
                com.druzod.fraud.engine.application.dto.EvaluateTransactionCommand.class);
        verify(useCase, times(1)).handle(captor.capture());
        assertEquals(TOPIC, captor.getValue().topic());
        assertEquals(2, captor.getValue().partition());
        assertEquals(7L, captor.getValue().offset());
        assertTrue(captor.getValue().eventId().isPresent());
        verify(ack, times(1)).acknowledge();
        verify(kafkaTemplate, never()).send(any(String.class), any(), any());
    }

    @Test
    void duplicateEventStillDelegatedToUseCaseWhichDecidesIdempotency() {
        // Real dedupe is the DB claim in the use case; the listener just delivers twice.
        when(useCase.handle(any()))
                .thenReturn(EvaluationResult.alreadyProcessed())
                .thenReturn(EvaluationResult.alreadyProcessed());

        listener.onMessage(record("CUST-00042", VALID_JSON, 7L), ack);
        listener.onMessage(record("CUST-00042", VALID_JSON, 7L), ack);

        verify(useCase, times(2)).handle(any());
        verify(ack, times(2)).acknowledge();
        verify(kafkaTemplate, never()).send(any(String.class), any(), any());
    }

    @Test
    void malformedJsonRoutedToDltKeyedByRecordKeyAndAcknowledged() {
        String bad = "{not json";
        listener.onMessage(record("CUST-00042", bad, 8L), ack);

        verify(kafkaTemplate, times(1)).send(eq(DLT), eq("CUST-00042"), eq(bad));
        verify(useCase, never()).handle(any());
        verify(ack, times(1)).acknowledge();
    }

    /** QA-D9(b): a numeric (non-string) amount violates the wire contract → DLT, no coercion. */
    @Test
    void numericAmountRejectedToDltNotCoerced() {
        String numeric = VALID_JSON.replace("\"18450.0000\"", "18450.0");
        listener.onMessage(record("CUST-00042", numeric, 11L), ack);

        verify(kafkaTemplate, times(1)).send(eq(DLT), eq("CUST-00042"), eq(numeric));
        verify(useCase, never()).handle(any());
        verify(ack, times(1)).acknowledge();
    }

    @Test
    void schemaInvalidPayloadRoutedToDltKeyedByCustomerIdWhenParseable() {
        String badEnum = VALID_JSON.replace("CARD_NOT_PRESENT", "PIGEON");
        listener.onMessage(record("some-key", badEnum, 9L), ack);

        verify(kafkaTemplate, times(1)).send(eq(DLT), eq("CUST-00042"), eq(badEnum));
        verify(useCase, never()).handle(any());
        verify(ack, times(1)).acknowledge();
    }

    @Test
    void unsupportedSchemaVersionRoutedToDlt() {
        String v2 = VALID_JSON.replace("\"schemaVersion\":1", "\"schemaVersion\":2");
        listener.onMessage(record("CUST-00042", v2, 10L), ack);
        verify(kafkaTemplate, times(1)).send(eq(DLT), eq("CUST-00042"), eq(v2));
        verify(useCase, never()).handle(any());
        verify(ack, times(1)).acknowledge();
    }

    @Test
    void malformedRecordDoesNotStallPartitionNextValidProcessed() {
        when(useCase.handle(any())).thenReturn(EvaluationResult.alreadyProcessed());

        listener.onMessage(record("CUST-00042", "garbage", 11L), ack);
        listener.onMessage(record("CUST-00042", VALID_JSON, 12L), ack);

        verify(useCase, times(1)).handle(any());
        verify(ack, times(2)).acknowledge();
    }

    @Test
    void infrastructureFailurePropagatesUnacknowledged() {
        when(useCase.handle(any())).thenThrow(new IllegalStateException("db down"));

        assertThrows(IllegalStateException.class,
                () -> listener.onMessage(record("CUST-00042", VALID_JSON, 13L), ack));
        verify(ack, never()).acknowledge();
        verify(kafkaTemplate, never()).send(any(String.class), any(), any());
    }

    @Test
    void dltPublishFailurePropagatesAndDoesNotAcknowledge() {
        when(kafkaTemplate.send(any(String.class), any(String.class), any(String.class)))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("broker down")));

        assertThrows(IllegalStateException.class,
                () -> listener.onMessage(record("CUST-00042", "garbage", 14L), ack));
        verify(ack, never()).acknowledge();
        verify(useCase, never()).handle(any());
    }
}
