package com.druzod.fraud.engine.application.dto;

import com.druzod.fraud.engine.domain.model.EventId;
import com.druzod.fraud.engine.domain.model.Transaction;

import java.util.Objects;
import java.util.Optional;

/**
 * Input to EvaluateTransactionUseCase.
 * Kafka path carries eventId/topic/partition/offset for the idempotency claim (D4);
 * the synchronous REST path carries none (empty Optional / sentinel values).
 */
public record EvaluateTransactionCommand(
        Transaction transaction,
        Optional<EventId> eventId,
        String topic,
        int partition,
        long offset
) {
    public EvaluateTransactionCommand {
        Objects.requireNonNull(transaction, "transaction");
        eventId = eventId == null ? Optional.empty() : eventId;
        topic = topic == null ? "" : topic;
    }

    public static EvaluateTransactionCommand sync(Transaction transaction) {
        return new EvaluateTransactionCommand(transaction, Optional.empty(), "", -1, -1L);
    }

    public static EvaluateTransactionCommand fromKafka(Transaction transaction, EventId eventId,
                                                       String topic, int partition, long offset) {
        return new EvaluateTransactionCommand(transaction, Optional.of(eventId), topic, partition, offset);
    }

    public boolean isKafkaEvent() {
        return eventId.isPresent();
    }
}
