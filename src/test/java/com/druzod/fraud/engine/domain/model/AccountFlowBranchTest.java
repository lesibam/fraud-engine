package com.druzod.fraud.engine.domain.model;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AccountFlowBranchTest {

    @Test
    void constructor_withZeroAmount_createsInstance() {
        var flow = new AccountFlow(
                new EventId(UUID.randomUUID()),
                new CustomerId("CUST-123"),
                FlowType.CREDIT,
                new Money(new BigDecimal("0.00"), "ZAR"),
                new MerchantId("MER-123"),
                new BigDecimal("5000.00"),
                Instant.parse("2026-12-14T10:00:00Z")
        );

        assertEquals(0, new BigDecimal("0.00").compareTo(flow.amount().amount()));
    }

    @Test
    void constructor_withNegativeAmount_throws() {
        assertThrows(IllegalArgumentException.class, () -> new AccountFlow(
                new EventId(UUID.randomUUID()),
                new CustomerId("CUST-123"),
                FlowType.CREDIT,
                new Money(new BigDecimal("-100.00"), "ZAR"),
                new MerchantId("MER-123"),
                new BigDecimal("5000.00"),
                Instant.parse("2026-12-14T10:00:00Z")
        ));
    }

    @Test
    void constructor_withDifferentCurrencies() {
        var zarFlow = new AccountFlow(
                new EventId(UUID.randomUUID()),
                new CustomerId("CUST-1"),
                FlowType.CREDIT,
                new Money(new BigDecimal("100.00"), "ZAR"),
                new MerchantId("MER-1"),
                new BigDecimal("5000.00"),
                Instant.parse("2026-12-14T10:00:00Z")
        );

        var usdFlow = new AccountFlow(
                new EventId(UUID.randomUUID()),
                new CustomerId("CUST-2"),
                FlowType.CREDIT,
                new Money(new BigDecimal("100.00"), "USD"),
                new MerchantId("MER-2"),
                new BigDecimal("5000.00"),
                Instant.parse("2026-12-14T10:00:00Z")
        );

        assertEquals("ZAR", zarFlow.amount().currency());
        assertEquals("USD", usdFlow.amount().currency());
    }

    @Test
    void constructor_withVeryLargeAmount() {
        var flow = new AccountFlow(
                new EventId(UUID.randomUUID()),
                new CustomerId("CUST-1"),
                FlowType.CREDIT,
                new Money(new BigDecimal("999999999.9999"), "ZAR"),
                new MerchantId("MER-1"),
                new BigDecimal("999999999.9999"),
                Instant.parse("2026-12-14T10:00:00Z")
        );

        assertEquals(0, new BigDecimal("999999999.9999").compareTo(flow.amount().amount()));
    }

    @Test
    void constructor_withNegativeBalanceAfter_createsInstance() {
        // Overdraft scenario
        var flow = new AccountFlow(
                new EventId(java.util.UUID.randomUUID()),
                new CustomerId("CUST-1"),
                FlowType.DEBIT,
                new Money(new BigDecimal("1000.00"), "ZAR"),
                new MerchantId("MER-1"),
                new BigDecimal("-500.00"),
                Instant.parse("2026-12-14T10:00:00Z")
        );

        assertEquals(0, new BigDecimal("-500.00").compareTo(flow.balanceAfter()));
    }

    @Test
    void equals_differentEventId_notEqual() {
        var flow1 = new AccountFlow(
                new EventId(java.util.UUID.randomUUID()),
                new CustomerId("CUST-1"),
                FlowType.CREDIT,
                new Money(new BigDecimal("100.00"), "ZAR"),
                new MerchantId("MER-1"),
                new BigDecimal("5000.00"),
                Instant.parse("2026-12-14T10:00:00Z")
        );

        var flow2 = new AccountFlow(
                new EventId(java.util.UUID.randomUUID()), // Different eventId
                new CustomerId("CUST-1"),
                FlowType.CREDIT,
                new Money(new BigDecimal("100.00"), "ZAR"),
                new MerchantId("MER-1"),
                new BigDecimal("5000.00"),
                Instant.parse("2026-12-14T10:00:00Z")
        );

        assertNotEquals(flow1, flow2);
    }

    @Test
    void equals_differentCustomerId_notEqual() {
        var eventId = java.util.UUID.randomUUID();
        var flow1 = new AccountFlow(
                new EventId(java.util.UUID.randomUUID()),
                new CustomerId("CUST-1"),
                FlowType.CREDIT,
                new Money(new BigDecimal("100.00"), "ZAR"),
                new MerchantId("MER-1"),
                new BigDecimal("5000.00"),
                Instant.parse("2026-12-14T10:00:00Z")
        );

        var flow2 = new AccountFlow(
                new EventId(java.util.UUID.randomUUID()),
                new CustomerId("CUST-2"), // Different customer
                FlowType.CREDIT,
                new Money(new BigDecimal("100.00"), "ZAR"),
                new MerchantId("MER-1"),
                new BigDecimal("5000.00"),
                Instant.parse("2026-12-14T10:00:00Z")
        );

        assertNotEquals(flow1, flow2);
    }

    @Test
    void equals_differentFlowType_notEqual() {
        var eventId = java.util.UUID.randomUUID();
        var flow1 = new AccountFlow(
                new EventId(java.util.UUID.randomUUID()),
                new CustomerId("CUST-1"),
                FlowType.CREDIT,
                new Money(new BigDecimal("100.00"), "ZAR"),
                new MerchantId("MER-1"),
                new BigDecimal("5000.00"),
                Instant.parse("2026-12-14T10:00:00Z")
        );

        var flow2 = new AccountFlow(
                new EventId(eventId),
                new CustomerId("CUST-1"),
                FlowType.DEBIT, // Different flow type
                new Money(new BigDecimal("100.00"), "ZAR"),
                new MerchantId("MER-1"),
                new BigDecimal("5000.00"),
                Instant.parse("2026-12-14T10:00:00Z")
        );

        assertNotEquals(flow1, flow2);
    }

    @Test
    void equals_differentAmount_notEqual() {
        var eventId = java.util.UUID.randomUUID();
        var flow1 = new AccountFlow(
                new EventId(java.util.UUID.randomUUID()),
                new CustomerId("CUST-1"),
                FlowType.CREDIT,
                new Money(new BigDecimal("100.00"), "ZAR"),
                new MerchantId("MER-1"),
                new BigDecimal("5000.00"),
                Instant.parse("2026-12-14T10:00:00Z")
        );

        var flow2 = new AccountFlow(
                new EventId(eventId),
                new CustomerId("CUST-1"),
                FlowType.CREDIT,
                new Money(new BigDecimal("200.00"), "ZAR"), // Different amount
                new MerchantId("MER-1"),
                new BigDecimal("5000.00"),
                Instant.parse("2026-12-14T10:00:00Z")
        );

        assertNotEquals(flow1, flow2);
    }

    @Test
    void equals_differentMerchant_notEqual() {
        var eventId = java.util.UUID.randomUUID();
        var flow1 = new AccountFlow(
                new EventId(java.util.UUID.randomUUID()),
                new CustomerId("CUST-1"),
                FlowType.CREDIT,
                new Money(new BigDecimal("100.00"), "ZAR"),
                new MerchantId("MER-1"),
                new BigDecimal("5000.00"),
                Instant.parse("2026-12-14T10:00:00Z")
        );

        var flow2 = new AccountFlow(
                new EventId(eventId),
                new CustomerId("CUST-1"),
                FlowType.CREDIT,
                new Money(new BigDecimal("100.00"), "ZAR"),
                new MerchantId("MER-2"), // Different merchant
                new BigDecimal("5000.00"),
                Instant.parse("2026-12-14T10:00:00Z")
        );

        assertNotEquals(flow1, flow2);
    }

    @Test
    void equals_differentBalanceAfter_notEqual() {
        var eventId = java.util.UUID.randomUUID();
        var flow1 = new AccountFlow(
                new EventId(java.util.UUID.randomUUID()),
                new CustomerId("CUST-1"),
                FlowType.CREDIT,
                new Money(new BigDecimal("100.00"), "ZAR"),
                new MerchantId("MER-1"),
                new BigDecimal("5000.00"),
                Instant.parse("2026-12-14T10:00:00Z")
        );

        var flow2 = new AccountFlow(
                new EventId(eventId),
                new CustomerId("CUST-1"),
                FlowType.CREDIT,
                new Money(new BigDecimal("100.00"), "ZAR"),
                new MerchantId("MER-1"),
                new BigDecimal("4000.00"), // Different balance
                Instant.parse("2026-12-14T10:00:00Z")
        );

        assertNotEquals(flow1, flow2);
    }

    @Test
    void equals_differentOccurredAt_notEqual() {
        var flow1 = new AccountFlow(
                new EventId(java.util.UUID.randomUUID()),
                new CustomerId("CUST-1"),
                FlowType.CREDIT,
                new Money(new BigDecimal("100.00"), "ZAR"),
                new MerchantId("MER-1"),
                new BigDecimal("5000.00"),
                Instant.parse("2026-12-14T10:00:00Z")
        );

        var flow2 = new AccountFlow(
                new EventId(java.util.UUID.randomUUID()),
                new CustomerId("CUST-1"),
                FlowType.CREDIT,
                new Money(new BigDecimal("100.00"), "ZAR"),
                new MerchantId("MER-1"),
                new BigDecimal("5000.00"),
                Instant.parse("2026-12-14T11:00:00Z") // Different time
        );

        assertNotEquals(flow1, flow2);
    }

    @Test
    void equals_null_notEqual() {
        var flow = new AccountFlow(
                new EventId(java.util.UUID.randomUUID()),
                new CustomerId("CUST-1"),
                FlowType.CREDIT,
                new Money(new BigDecimal("100.00"), "ZAR"),
                new MerchantId("MER-1"),
                new BigDecimal("5000.00"),
                Instant.parse("2026-12-14T10:00:00Z")
        );

        assertNotEquals(null, flow);
        assertNotEquals(flow, "not a flow");
    }
}
