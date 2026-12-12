package com.druzod.fraud.engine.adapter.in.kafka;

import com.druzod.fraud.engine.domain.model.Channel;
import com.druzod.fraud.engine.domain.model.TransactionCategory;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PayloadMapperTest {

    private final PayloadMapper mapper = new PayloadMapper();

    private TransactionEventPayload valid() {
        return new TransactionEventPayload(
                "0193f2a1-7c4e-7a3b-9f21-1d4c8e6b2a90", 1,
                "0193f2a1-7c4e-7a3b-9f21-1d4c8e6b2a91", "TXN-2026-00841233", "CUST-00042",
                "18450.0000", "ZAR", "MER-9981", "5812", "ZA",
                "CARD_NOT_PRESENT", "dev-7f21a", "ENTERTAINMENT", "2026-12-11T18:22:01Z");
    }

    private TransactionEventPayload with(String eventId, Integer schemaVersion, String transactionId,
                                         String customerId, String amount, String currency,
                                         String mcc, String country, String channel,
                                         String category, String occurredAt) {
        var v = valid();
        return new TransactionEventPayload(
                eventId != null ? eventId : v.eventId(),
                schemaVersion != null ? schemaVersion : v.schemaVersion(),
                transactionId != null ? transactionId : v.transactionId(),
                v.externalId(),
                customerId != null ? customerId : v.customerId(),
                amount != null ? amount : v.amount(),
                currency != null ? currency : v.currency(),
                v.merchantId(),
                mcc != null ? mcc : v.merchantCategoryCode(),
                country != null ? country : v.country(),
                channel != null ? channel : v.channel(),
                v.deviceId(),
                category != null ? category : v.category(),
                occurredAt != null ? occurredAt : v.occurredAt());
    }

    @Test
    void mapsValidPayloadToKafkaCommand() {
        var cmd = mapper.toCommand(valid(), "fraud.transactions.categorized.v1", 3, 42L);
        var tx = cmd.transaction();
        assertEquals("TXN-2026-00841233", tx.externalId());
        assertEquals("CUST-00042", tx.customerId().value());
        assertEquals(new BigDecimal("18450.0000"), tx.amount().amount());
        assertEquals("ZAR", tx.amount().currency());
        assertEquals("MER-9981", tx.merchantId().value());
        assertEquals("5812", tx.merchantCategoryCode());
        assertEquals("ZA", tx.country().value());
        assertEquals(Channel.CARD_NOT_PRESENT, tx.channel());
        assertEquals("dev-7f21a", tx.deviceId());
        assertEquals(TransactionCategory.ENTERTAINMENT, tx.category());
        assertEquals(Instant.parse("2026-12-11T18:22:01Z"), tx.occurredAt());
        assertTrue(cmd.isKafkaEvent());
        assertEquals("0193f2a1-7c4e-7a3b-9f21-1d4c8e6b2a90", cmd.eventId().orElseThrow().value().toString());
        assertEquals("fraud.transactions.categorized.v1", cmd.topic());
        assertEquals(3, cmd.partition());
        assertEquals(42L, cmd.offset());
    }

    @Test
    void deviceIdIsOptional() {
        var v = valid();
        var p = new TransactionEventPayload(v.eventId(), v.schemaVersion(), v.transactionId(), v.externalId(),
                v.customerId(), v.amount(), v.currency(), v.merchantId(), v.merchantCategoryCode(),
                v.country(), v.channel(), null, v.category(), v.occurredAt());
        assertEquals(null, mapper.toCommand(p, "t", 0, 0L).transaction().deviceId());
    }

    @Test
    void nullPayloadRejected() {
        assertThrows(InvalidPayloadException.class, () -> mapper.toCommand(null, "t", 0, 0L));
    }

    @Test
    void unsupportedSchemaVersionRejected() {
        var p = with(null, 2, null, null, null, null, null, null, null, null, null);
        assertThrows(InvalidPayloadException.class, () -> mapper.toCommand(p, "t", 0, 0L));
    }

    @Test
    void missingSchemaVersionRejected() {
        var v = valid();
        var p = new TransactionEventPayload(v.eventId(), null, v.transactionId(), v.externalId(),
                v.customerId(), v.amount(), v.currency(), v.merchantId(), v.merchantCategoryCode(),
                v.country(), v.channel(), v.deviceId(), v.category(), v.occurredAt());
        assertThrows(InvalidPayloadException.class, () -> mapper.toCommand(p, "t", 0, 0L));
    }

    @Test
    void badFieldsRejectedAsInvalidPayload() {
        // bad amount text / negative / scale > 4 (Money UNNECESSARY)
        assertThrows(InvalidPayloadException.class,
                () -> mapper.toCommand(with(null, null, null, null, "abc", null, null, null, null, null, null), "t", 0, 0));
        assertThrows(InvalidPayloadException.class,
                () -> mapper.toCommand(with(null, null, null, null, "-1.0000", null, null, null, null, null, null), "t", 0, 0));
        assertThrows(InvalidPayloadException.class,
                () -> mapper.toCommand(with(null, null, null, null, "1.00001", null, null, null, null, null, null), "t", 0, 0));
        // bad currency length, country length, MCC, enum values, uuid, instant
        assertThrows(InvalidPayloadException.class,
                () -> mapper.toCommand(with(null, null, null, null, null, "ZARR", null, null, null, null, null), "t", 0, 0));
        assertThrows(InvalidPayloadException.class,
                () -> mapper.toCommand(with(null, null, null, null, null, null, null, "ZAR", null, null, null), "t", 0, 0));
        assertThrows(InvalidPayloadException.class,
                () -> mapper.toCommand(with(null, null, null, null, null, null, "581", null, null, null, null), "t", 0, 0));
        assertThrows(InvalidPayloadException.class,
                () -> mapper.toCommand(with(null, null, null, null, null, null, "58AB", null, null, null, null), "t", 0, 0));
        assertThrows(InvalidPayloadException.class,
                () -> mapper.toCommand(with(null, null, null, null, null, null, null, null, "PIGEON", null, null), "t", 0, 0));
        assertThrows(InvalidPayloadException.class,
                () -> mapper.toCommand(with(null, null, null, null, null, null, null, null, null, "FUN", null), "t", 0, 0));
        assertThrows(InvalidPayloadException.class,
                () -> mapper.toCommand(with("not-a-uuid", null, null, null, null, null, null, null, null, null, null), "t", 0, 0));
        assertThrows(InvalidPayloadException.class,
                () -> mapper.toCommand(with(null, null, "nope", null, null, null, null, null, null, null, null), "t", 0, 0));
        assertThrows(InvalidPayloadException.class,
                () -> mapper.toCommand(with(null, null, null, null, null, null, null, null, null, null, "yesterday"), "t", 0, 0));
        assertThrows(InvalidPayloadException.class,
                () -> mapper.toCommand(with(null, null, null, " ", null, null, null, null, null, null, null), "t", 0, 0));
    }
}
