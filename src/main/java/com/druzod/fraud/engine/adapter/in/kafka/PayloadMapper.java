package com.druzod.fraud.engine.adapter.in.kafka;

import com.druzod.fraud.engine.application.dto.EvaluateTransactionCommand;
import com.druzod.fraud.engine.domain.model.Channel;
import com.druzod.fraud.engine.domain.model.CountryCode;
import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.EventId;
import com.druzod.fraud.engine.domain.model.MerchantId;
import com.druzod.fraud.engine.domain.model.Money;
import com.druzod.fraud.engine.domain.model.Transaction;
import com.druzod.fraud.engine.domain.model.TransactionCategory;
import com.druzod.fraud.engine.domain.model.TransactionId;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.UUID;

/**
 * Converts a deserialised {@link TransactionEventPayload} into an
 * {@link EvaluateTransactionCommand} via {@code fromKafka}, carrying the record's
 * topic/partition/offset for the idempotency claim (dev-guide D4).
 *
 * <p>Every schema/parse/validation failure — missing field, unsupported
 * {@code schemaVersion}, bad enum, bad amount/currency/country/MCC, bad UUID or
 * timestamp — is raised as {@link InvalidPayloadException} (non-retryable).
 */
public final class PayloadMapper {

    public static final int SUPPORTED_SCHEMA_VERSION = 1;

    public EvaluateTransactionCommand toCommand(TransactionEventPayload payload,
                                                String topic, int partition, long offset) {
        if (payload == null) {
            throw new InvalidPayloadException("payload is null");
        }
        if (payload.schemaVersion() == null) {
            throw new InvalidPayloadException("schemaVersion is missing");
        }
        if (payload.schemaVersion() != SUPPORTED_SCHEMA_VERSION) {
            throw new InvalidPayloadException(
                    "unsupported schemaVersion: " + payload.schemaVersion());
        }
        try {
            var transaction = new Transaction(
                    new TransactionId(parseUuid(payload.transactionId(), "transactionId")),
                    requireNonBlank(payload.externalId(), "externalId"),
                    new CustomerId(requireNonBlank(payload.customerId(), "customerId")),
                    new Money(parseAmount(payload.amount()), requireNonBlank(payload.currency(), "currency")),
                    new MerchantId(requireNonBlank(payload.merchantId(), "merchantId")),
                    requireMcc(payload.merchantCategoryCode()),
                    new CountryCode(requireNonBlank(payload.country(), "country")),
                    parseChannel(payload.channel()),
                    payload.deviceId(),
                    parseCategory(payload.category()),
                    parseInstant(payload.occurredAt()));
            return EvaluateTransactionCommand.fromKafka(
                    transaction,
                    new EventId(parseUuid(payload.eventId(), "eventId")),
                    topic, partition, offset);
        } catch (InvalidPayloadException e) {
            throw e;
        } catch (RuntimeException e) {
            // Domain validation (Money/CountryCode/CustomerId/...), UUID/enum/Instant
            // parsing all land here: the payload, not the infrastructure, is at fault.
            throw new InvalidPayloadException("invalid transaction payload: " + e.getMessage(), e);
        }
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new InvalidPayloadException(field + " is missing");
        }
        return value;
    }

    private static UUID parseUuid(String value, String field) {
        requireNonBlank(value, field);
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException e) {
            throw new InvalidPayloadException(field + " is not a valid UUID: " + value, e);
        }
    }

    private static BigDecimal parseAmount(String value) {
        requireNonBlank(value, "amount");
        try {
            return new BigDecimal(value.trim());
        } catch (NumberFormatException e) {
            throw new InvalidPayloadException("amount is not a valid decimal: " + value, e);
        }
    }

    private static String requireMcc(String value) {
        requireNonBlank(value, "merchantCategoryCode");
        if (!value.matches("\\d{4}")) {
            throw new InvalidPayloadException(
                    "merchantCategoryCode must be 4 digits (ISO 18245 MCC): " + value);
        }
        return value;
    }

    private static Channel parseChannel(String value) {
        requireNonBlank(value, "channel");
        try {
            return Channel.valueOf(value.trim());
        } catch (IllegalArgumentException e) {
            throw new InvalidPayloadException("channel is not a valid Channel: " + value, e);
        }
    }

    private static TransactionCategory parseCategory(String value) {
        requireNonBlank(value, "category");
        try {
            return TransactionCategory.valueOf(value.trim());
        } catch (IllegalArgumentException e) {
            throw new InvalidPayloadException("category is not a valid TransactionCategory: " + value, e);
        }
    }

    private static Instant parseInstant(String value) {
        requireNonBlank(value, "occurredAt");
        try {
            return Instant.parse(value.trim());
        } catch (DateTimeParseException e) {
            throw new InvalidPayloadException("occurredAt is not a valid ISO-8601 instant: " + value, e);
        }
    }
}
