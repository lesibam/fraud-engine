package com.druzod.fraud.engine.domain.model;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class MerchantSenderRefTest {

    @Test
    void constructor_withAllFields_createsInstance() {
        var ref = new MerchantSenderRef(
                new CustomerId("CUST-123"),
                Instant.parse("2026-12-14T10:00:00Z")
        );

        assertEquals("CUST-123", ref.customerId().value());
        assertEquals(Instant.parse("2026-12-14T10:00:00Z"), ref.occurredAt());
    }

    @Test
    void constructor_nullCustomerId_throws() {
        assertThrows(NullPointerException.class, () -> new MerchantSenderRef(
                null,
                Instant.parse("2026-12-14T10:00:00Z")
        ));
    }

    @Test
    void constructor_nullOccurredAt_throws() {
        assertThrows(NullPointerException.class, () -> new MerchantSenderRef(
                new CustomerId("CUST-123"),
                null
        ));
    }

    @Test
    void equals_andHashCode_workCorrectly() {
        var occurredAt = Instant.parse("2026-12-14T10:00:00Z");
        var ref1 = new MerchantSenderRef(new CustomerId("CUST-123"), occurredAt);
        var ref2 = new MerchantSenderRef(new CustomerId("CUST-123"), occurredAt);
        var ref3 = new MerchantSenderRef(new CustomerId("CUST-456"), occurredAt);

        assertEquals(ref1, ref2);
        assertEquals(ref1.hashCode(), ref2.hashCode());
        assertNotEquals(ref1, ref3);
        assertNotEquals(ref1.hashCode(), ref3.hashCode());
    }

    @Test
    void toString_containsFields() {
        var ref = new MerchantSenderRef(
                new CustomerId("CUST-123"),
                Instant.parse("2026-12-14T10:00:00Z")
        );

        var toString = ref.toString();
        assertTrue(toString.contains("CUST-123"));
        assertTrue(toString.contains("2026-12-14T10:00:00Z"));
    }
}
