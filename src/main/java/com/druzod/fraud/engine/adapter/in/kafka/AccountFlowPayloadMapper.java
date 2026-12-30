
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
 * Converts {@link AccountFlowEventPayload} to a domain {@link AccountFlow}.
 * Validation failures are reported as {@link InvalidPayloadException}
 * (non-retryable → DLT).
 * REFUND/CHARGEBACK require merchantId (ratio facts key off it).
 */
public final class AccountFlowPayloadMapper {

    public static final int SUPPORTED_SCHEMA_VERSION = 1;

    public AccountFlow toFlow(AccountFlowEventPayload payload) {
        if (payload == null) {
            throw new InvalidPayloadException("payload is null");
        }

        validateSchemaVersion(payload.schemaVersion());

        var type = parseType(payload.flowType());

        try {
            return new AccountFlow(
                    new EventId(parseUuid(payload.eventId(), "eventId")),
                    new CustomerId(requireNonBlank(payload.customerId(), "customerId")),
                    type,
                    new Money(
                            parseDecimal(payload.amount(), "amount"),
                            requireNonBlank(payload.currency(), "currency")
                    ),
                    parseMerchantId(payload.merchantId(), type),
                    parseOptionalDecimal(payload.balanceAfter(), "balanceAfter"),
                    parseInstant(payload.occurredAt())
            );
        } catch (IllegalArgumentException e) {
            throw new InvalidPayloadException(
                    "invalid account flow payload: %s".formatted(e.getMessage()), e);
        }
    }

    private static void validateSchemaVersion(Integer version) {
        if (version == null) {
            throw new InvalidPayloadException("schemaVersion is missing");
        }

        if (version != SUPPORTED_SCHEMA_VERSION) {
            throw new InvalidPayloadException(
                    "unsupported schemaVersion: %d".formatted(version));
        }
    }

    private static MerchantId parseMerchantId(String value, FlowType type) {
        if (value == null || value.isBlank()) {
            if (type == FlowType.REFUND || type == FlowType.CHARGEBACK) {
                throw new InvalidPayloadException("merchantId is missing for " + type);
            }
            return null;
        }

        return new MerchantId(value.trim());
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new InvalidPayloadException("%s is missing".formatted(field));
        }
        return value.trim();
    }

    private static UUID parseUuid(String value, String field) {
        try {
            return UUID.fromString(requireNonBlank(value, field));
        } catch (IllegalArgumentException e) {
            throw new InvalidPayloadException(
                    "%s is not a valid UUID: %s".formatted(field, value), e);
        }
    }

    private static FlowType parseType(String value) {
        try {
            return FlowType.valueOf(requireNonBlank(value, "flowType"));
        } catch (IllegalArgumentException e) {
            throw new InvalidPayloadException(
                    "flowType is not a known FlowType: %s".formatted(value), e);
        }
    }

    private static BigDecimal parseDecimal(String value, String field) {
        try {
            return new BigDecimal(requireNonBlank(value, field));
        } catch (NumberFormatException e) {
            throw new InvalidPayloadException(
                    "%s is not a valid decimal: %s".formatted(field, value), e);
        }
    }

    private static BigDecimal parseOptionalDecimal(String value, String field) {
        return value == null || value.isBlank()
                ? null
                : parseDecimal(value, field);
    }

    private static Instant parseInstant(String value) {
        try {
            return Instant.parse(requireNonBlank(value, "occurredAt"));
        } catch (DateTimeParseException e) {
            throw new InvalidPayloadException(
                    "occurredAt is not a valid ISO-8601 instant: %s".formatted(value), e);
        }
    }
}
