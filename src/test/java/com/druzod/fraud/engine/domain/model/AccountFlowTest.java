package com.druzod.fraud.engine.domain.model;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AccountFlowTest {

    @Test
    void constructor_withAllFields_createsInstance() {
        var flow = new AccountFlow(
                new EventId(UUID.randomUUID()),
                new CustomerId("CUST-123"),
                FlowType.CREDIT,
                new Money(new BigDecimal("100.00"), "ZAR"),
                new MerchantId("MER-123"),
                new BigDecimal("5000.00"),
                Instant.parse("2026-12-14T10:00:00Z")
        );

        assertEquals("CUST-123", flow.customerId().value());
        assertEquals(FlowType.CREDIT, flow.flowType());
        assertEquals(0, new BigDecimal("100.00").compareTo(flow.amount().amount()));
        assertEquals("ZAR", flow.amount().currency());
        assertEquals("MER-123", flow.merchantId().value());
        assertEquals(0, new BigDecimal("5000.00").compareTo(flow.balanceAfter()));
    }

    @Test
    void constructor_withNullMerchantAndBalance_createsInstance() {
        var flow = new AccountFlow(
                new EventId(UUID.randomUUID()),
                new CustomerId("CUST-123"),
                FlowType.DEBIT,
                new Money(new BigDecimal("100.00"), "ZAR"),
                null,
                null,
                Instant.parse("2026-12-14T10:00:00Z")
        );

        assertNull(flow.merchantId());
        assertNull(flow.balanceAfter());
    }

    @Test
    void constructor_withDebitFlow_createsInstance() {
        var flow = new AccountFlow(
                new EventId(UUID.randomUUID()),
                new CustomerId("CUST-123"),
                FlowType.DEBIT,
                new Money(new BigDecimal("50.00"), "USD"),
                new MerchantId("MER-456"),
                new BigDecimal("1000.00"),
                Instant.parse("2026-12-14T15:30:00Z")
        );

        assertEquals(FlowType.DEBIT, flow.flowType());
        assertEquals("USD", flow.amount().currency());
        assertEquals(0, new BigDecimal("50.00").compareTo(flow.amount().amount()));
    }

    @Test
    void constructor_withRefundFlow_createsInstance() {
        var flow = new AccountFlow(
                new EventId(UUID.randomUUID()),
                new CustomerId("CUST-123"),
                FlowType.REFUND,
                new Money(new BigDecimal("200.00"), "EUR"),
                new MerchantId("MER-789"),
                new BigDecimal("5000.00"),
                Instant.parse("2026-12-14T12:00:00Z")
        );

        assertEquals(FlowType.REFUND, flow.flowType());
        assertEquals("EUR", flow.amount().currency());
        assertEquals("MER-789", flow.merchantId().value());
    }

    @Test
    void constructor_withChargebackFlow_createsInstance() {
        var flow = new AccountFlow(
                new EventId(UUID.randomUUID()),
                new CustomerId("CUST-123"),
                FlowType.CHARGEBACK,
                new Money(new BigDecimal("150.00"), "GBP"),
                new MerchantId("MER-999"),
                new BigDecimal("3000.00"),
                Instant.parse("2026-12-14T18:00:00Z")
        );

        assertEquals(FlowType.CHARGEBACK, flow.flowType());
        assertEquals("GBP", flow.amount().currency());
        assertEquals("MER-999", flow.merchantId().value());
    }

    @Test
    void equals_andHashCode_workCorrectly() {
        var eventId = UUID.randomUUID();
        var flow1 = new AccountFlow(
                new EventId(eventId),
                new CustomerId("CUST-123"),
                FlowType.CREDIT,
                new Money(new BigDecimal("100.00"), "ZAR"),
                new MerchantId("MER-123"),
                new BigDecimal("5000.00"),
                Instant.parse("2026-12-14T10:00:00Z")
        );

        var flow2 = new AccountFlow(
                new EventId(eventId),
                new CustomerId("CUST-123"),
                FlowType.CREDIT,
                new Money(new BigDecimal("100.00"), "ZAR"),
                new MerchantId("MER-123"),
                new BigDecimal("5000.00"),
                Instant.parse("2026-12-14T10:00:00Z")
        );

        assertEquals(flow1, flow2);
        assertEquals(flow1.hashCode(), flow2.hashCode());
    }

    @Test
    void toString_containsAllFields() {
        var flow = new AccountFlow(
                new EventId(UUID.randomUUID()),
                new CustomerId("CUST-123"),
                FlowType.CREDIT,
                new Money(new BigDecimal("100.00"), "ZAR"),
                new MerchantId("MER-123"),
                new BigDecimal("5000.00"),
                Instant.parse("2026-12-14T10:00:00Z")
        );

        var toString = flow.toString();
        assertTrue(toString.contains("CUST-123"));
        assertTrue(toString.contains("CREDIT"));
        assertTrue(toString.contains("100.00"));
        assertTrue(toString.contains("ZAR"));
        assertTrue(toString.contains("MER-123"));
        assertTrue(toString.contains("5000.00"));
    }
}
