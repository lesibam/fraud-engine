package com.druzod.fraud.engine.domain.model;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PhaseDModelTest {

    @Test
    void accountFlowValidatesRequiredFields() {
        var eventId = new EventId(UUID.randomUUID());
        var customerId = new CustomerId("C1");
        var amount = new Money(new BigDecimal("100.00"), "ZAR");
        var occurredAt = Instant.parse("2026-01-01T00:00:00Z");

        // Valid creation
        var flow = new AccountFlow(eventId, customerId, FlowType.CREDIT, amount, null, null, occurredAt);
        assertEquals(eventId, flow.eventId());
        assertEquals(customerId, flow.customerId());
        assertEquals(FlowType.CREDIT, flow.flowType());
        assertEquals(amount, flow.amount());
        assertNull(flow.merchantId());
        assertNull(flow.balanceAfter());
        assertEquals(occurredAt, flow.occurredAt());

        // Null eventId
        assertThrows(NullPointerException.class, () -> new AccountFlow(
                null, customerId, FlowType.CREDIT, amount, null, null, occurredAt));

        // Null customerId
        assertThrows(NullPointerException.class, () -> new AccountFlow(
                eventId, null, FlowType.CREDIT, amount, null, null, occurredAt));

        // Null flowType
        assertThrows(NullPointerException.class, () -> new AccountFlow(
                eventId, customerId, null, amount, null, null, occurredAt));

        // Null amount
        assertThrows(NullPointerException.class, () -> new AccountFlow(
                eventId, customerId, FlowType.CREDIT, null, null, null, occurredAt));

        // Null occurredAt
        assertThrows(NullPointerException.class, () -> new AccountFlow(
                eventId, customerId, FlowType.CREDIT, amount, null, null, null));
    }

    @Test
    void accountFlowWithOptionalFields() {
        var eventId = new EventId(UUID.randomUUID());
        var customerId = new CustomerId("C1");
        var merchantId = new MerchantId("M1");
        var amount = new Money(new BigDecimal("100.00"), "ZAR");
        var balanceAfter = new BigDecimal("1000.00");
        var occurredAt = Instant.parse("2026-01-01T00:00:00Z");

        var flow = new AccountFlow(eventId, customerId, FlowType.REFUND, amount, merchantId, balanceAfter, occurredAt);
        assertEquals(merchantId, flow.merchantId());
        assertEquals(balanceAfter, flow.balanceAfter());
    }

    @Test
    void flowTypeValues() {
        assertEquals(4, FlowType.values().length);
        assertEquals(FlowType.CREDIT, FlowType.valueOf("CREDIT"));
        assertEquals(FlowType.DEBIT, FlowType.valueOf("DEBIT"));
        assertEquals(FlowType.REFUND, FlowType.valueOf("REFUND"));
        assertEquals(FlowType.CHARGEBACK, FlowType.valueOf("CHARGEBACK"));
    }

    @Test
    void labeledEvaluationRefValidatesRequiredFields() {
        var evaluationId = UUID.randomUUID();
        var transactionId = new TransactionId(UUID.randomUUID());
        var outcome = FraudOutcome.CONFIRMED_FRAUD;

        // Valid creation
        var ref = new LabeledEvaluationRef(evaluationId, transactionId, outcome);
        assertEquals(evaluationId, ref.evaluationId());
        assertEquals(transactionId, ref.transactionId());
        assertEquals(outcome, ref.outcome());

        // Null evaluationId
        assertThrows(NullPointerException.class, () -> new LabeledEvaluationRef(
                null, transactionId, outcome));

        // Null transactionId
        assertThrows(NullPointerException.class, () -> new LabeledEvaluationRef(
                evaluationId, null, outcome));

        // Null outcome
        assertThrows(NullPointerException.class, () -> new LabeledEvaluationRef(
                evaluationId, transactionId, null));
    }

    @Test
    void merchantSenderRefValidatesRequiredFields() {
        var customerId = new CustomerId("C1");
        var occurredAt = Instant.parse("2026-01-01T00:00:00Z");

        // Valid creation
        var ref = new MerchantSenderRef(customerId, occurredAt);
        assertEquals(customerId, ref.customerId());
        assertEquals(occurredAt, ref.occurredAt());

        // Null customerId
        assertThrows(NullPointerException.class, () -> new MerchantSenderRef(
                null, occurredAt));

        // Null occurredAt
        assertThrows(NullPointerException.class, () -> new MerchantSenderRef(
                customerId, null));
    }
}
