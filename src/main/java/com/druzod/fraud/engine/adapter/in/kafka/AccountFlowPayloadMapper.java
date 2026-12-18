package com.druzod.fraud.engine.adapter.in.kafka;

import com.druzod.fraud.engine.domain.model.AccountFlow;
import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.EventId;
import com.druzod.fraud.engine.domain.model.FlowType;
import com.druzod.fraud.engine.domain.model.MerchantId;
import com.druzod.fraud.engine.domain.model.Money;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.UUID;

/**
 * Converts {@link AccountFlowEventPayload} to a domain {@link AccountFlow}; every
 * validation failure is {@link InvalidPayloadException} (non-retryable → DLT).
 * REFUND/CHARGEBACK require merchantId (ratio facts key off it).
 */
public final class AccountFlowPayloadMapper {

    public static final int SUPPORTED_SCHEMA_VERSION = 1;

    public AccountFlow toFlow(AccountFlowEventPayload payload) {
        if (payload == null) {
            throw new InvalidPayloadException("payload is null");
        }
        if (payload.schemaVersion() == null) {
            throw new InvalidPayloadException("schemaVersion is missing");
        }
        if (payload.schemaVersion() != SUPPORTED_SCHEMA_VERSION) {
            throw new InvalidPayloadException("unsupported schemaVersion: " + payload.schemaVersion());
        }
        try {
            var type = parseType(payload.flowType());
            MerchantId merchant = null;
            if (payload.merchantId() != null && !payload.merchantId().isBlank()) {
                merchant = new MerchantId(payload.merchantId());
            } else if (type == FlowType.REFUND || type == FlowType.CHARGEBACK) {
                throw new InvalidPayloadException("merchantId is missing for " + type);
            }
            return new AccountFlow(
                    new EventId(parseUuid(payload.eventId(), "eventId")),
                    new CustomerId(requireNonBlank(payload.customerId(), "customerId")),
                    type,
                    new Money(parseDecimal(payload.amount(), "amount"),
                            requireNonBlank(payload.currency(), "currency")),
                    merchant,
                    payload.balanceAfter() == null || payload.balanceAfter().isBlank()
                            ? null : parseDecimal(payload.balanceAfter(), "balanceAfter"),
                    parseInstant(payload.occurredAt()));
        } catch (InvalidPayloadException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new InvalidPayloadException("invalid account flow payload: " + e.getMessage(), e);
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

    private static FlowType parseType(String value) {
        requireNonBlank(value, "flowType");
        try {
            return FlowType.valueOf(value.trim());
        } catch (IllegalArgumentException e) {
            throw new InvalidPayloadException("flowType is not a known FlowType: " + value, e);
        }
    }

    private static BigDecimal parseDecimal(String value, String field) {
        requireNonBlank(value, field);
        try {
            return new BigDecimal(value.trim());
        } catch (NumberFormatException e) {
            throw new InvalidPayloadException(field + " is not a valid decimal: " + value, e);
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
