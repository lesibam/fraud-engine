package com.druzod.fraud.engine.adapter.in.rest.dto;

import com.druzod.fraud.engine.domain.model.Channel;
import com.druzod.fraud.engine.domain.model.TransactionCategory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/**
 * REST request DTO for POST /evaluations. Distinct from domain/application types (§8):
 * no domain record crosses the HTTP boundary. {@code amount} is a String (never a JSON
 * number) per §5.3 to avoid floating-point corruption; it is parsed to BigDecimal by the
 * controller mapper. {@code transactionId} is optional; when absent the controller
 * generates one.
 */
public record TransactionRequest(
        String transactionId,

        @NotBlank(message = "externalId is required")
        @Size(max = 128, message = "externalId must be at most 128 chars")
        String externalId,

        @NotBlank(message = "customerId is required")
        @Size(max = 64, message = "customerId must be at most 64 chars")
        String customerId,

        @NotBlank(message = "amount is required")
        @Pattern(regexp = "\\d+(\\.\\d+)?", message = "amount must be a non-negative decimal string")
        String amount,

        @NotBlank(message = "currency is required")
        @Pattern(regexp = "[A-Za-z]{3}", message = "currency must be a 3-letter ISO-4217 code")
        String currency,

        @NotBlank(message = "merchantId is required")
        @Size(max = 64, message = "merchantId must be at most 64 chars")
        String merchantId,

        @NotBlank(message = "merchantCategoryCode is required")
        @Pattern(regexp = "\\d{4}", message = "merchantCategoryCode must be 4 digits (ISO 18245 MCC)")
        String merchantCategoryCode,

        @NotBlank(message = "country is required")
        @Pattern(regexp = "[A-Za-z]{2}", message = "country must be exactly 2 chars")
        String country,

        @NotNull(message = "channel is required")
        Channel channel,

        String deviceId,

        @NotNull(message = "category is required")
        TransactionCategory category,

        @NotNull(message = "occurredAt is required")
        Instant occurredAt
) {
}
