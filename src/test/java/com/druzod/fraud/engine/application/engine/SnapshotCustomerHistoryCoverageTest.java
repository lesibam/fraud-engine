package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.model.*;
import com.druzod.fraud.engine.domain.rule.CustomerHistory;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SnapshotCustomerHistoryCoverageTest {

    private static final Instant REFERENCE = Instant.parse("2026-01-01T12:00:00Z");
    private static final String CURRENCY = "ZAR";

    private Transaction txn(CustomerId customerId, BigDecimal amount, Instant occurredAt, MerchantId merchantId, String mcc, String country, String category) {
        return new Transaction(
                new TransactionId(java.util.UUID.randomUUID()),
                "ext-" + java.util.UUID.randomUUID(),
                customerId,
                new Money(amount, CURRENCY),
                merchantId,
                mcc,
                new CountryCode(country),
                Channel.CARD_NOT_PRESENT,
                null,
                TransactionCategory.valueOf(category),
                occurredAt
        );
    }

    @Test
    void emptySnapshot() {
        var history = SnapshotCustomerHistory.empty(REFERENCE, CURRENCY);
        assertTrue(history.isEmpty());
        assertEquals(0, history.countWithin(Duration.ofDays(1)));
        assertEquals(Optional.empty(), history.previousTransaction());
        assertEquals(Optional.empty(), history.medianAmount(Duration.ofDays(1)));
        assertTrue(history.countriesWithin(Duration.ofDays(1)).isEmpty());
        assertTrue(history.habitualHours().isEmpty());
        assertEquals(new Money(BigDecimal.ZERO, CURRENCY), history.sumWithin(Duration.ofDays(1)));
        assertFalse(history.hasTransactedWith(new MerchantId("M1")));
    }

    @Test
    void filtersTransactionsAfterReference() {
        var customerId = new CustomerId("C1");
        var prior = List.of(
                txn(customerId, new BigDecimal("100"), REFERENCE.minusSeconds(3600), new MerchantId("M1"), "5812", "ZA", "OTHER"), // 1 hour before
                txn(customerId, new BigDecimal("200"), REFERENCE.plusSeconds(3600), new MerchantId("M2"), "5812", "ZA", "OTHER")  // 1 hour after - should be filtered
        );
        var history = new SnapshotCustomerHistory(prior, REFERENCE, CURRENCY);

        assertEquals(1, history.countWithin(Duration.ofDays(1)));
        assertEquals(0, history.sumWithin(Duration.ofDays(1)).amount().compareTo(new BigDecimal("100")));
    }

    @Test
    void withinWindow() {
        var customerId = new CustomerId("C1");
        var prior = List.of(
                txn(customerId, new BigDecimal("100"), REFERENCE.minusSeconds(7200), new MerchantId("M1"), "5812", "ZA", "OTHER"), // 2 hours
                txn(customerId, new BigDecimal("200"), REFERENCE.minusSeconds(3600), new MerchantId("M2"), "5812", "ZA", "OTHER"), // 1 hour
                txn(customerId, new BigDecimal("300"), REFERENCE.minusSeconds(86400), new MerchantId("M3"), "5812", "ZA", "OTHER")  // 1 day
        );
        var history = new SnapshotCustomerHistory(prior, REFERENCE, CURRENCY);

        // 3-hour window - should include 2h and 1h ago
        var within3h = history.within(Duration.ofHours(3));
        assertEquals(2, within3h.size());
        assertEquals(0, history.sumWithin(Duration.ofHours(3)).amount().compareTo(new BigDecimal("300")));

        // 25-hour window - should include all 3
        var within25h = history.within(Duration.ofHours(25));
        assertEquals(3, within25h.size());
    }

    @Test
    void sumWithinSkipsOtherCurrencies() {
        var customerId = new CustomerId("C1");
        var prior = List.of(
                txn(customerId, new BigDecimal("100"), REFERENCE.minusSeconds(3600), new MerchantId("M1"), "5812", "ZA", "OTHER"),
                // Different currency - should be skipped
                new Transaction(
                        new TransactionId(java.util.UUID.randomUUID()), "ext2", customerId,
                        new Money(new BigDecimal("50"), "USD"), new MerchantId("M2"), "5812",
                        new CountryCode("ZA"), Channel.CARD_NOT_PRESENT, null, TransactionCategory.OTHER,
                        REFERENCE.minusSeconds(1800)
                )
        );
        var history = new SnapshotCustomerHistory(prior, REFERENCE, CURRENCY);

        // Only ZAR transactions counted
        assertEquals(0, history.sumWithin(Duration.ofHours(1)).amount().compareTo(new BigDecimal("100")));
    }

    @Test
    void previousTransactionReturnsMostRecent() {
        var customerId = new CustomerId("C1");
        var prior = List.of(
                txn(customerId, new BigDecimal("100"), REFERENCE.minusSeconds(7200), new MerchantId("M1"), "5812", "ZA", "OTHER"),
                txn(customerId, new BigDecimal("200"), REFERENCE.minusSeconds(3600), new MerchantId("M2"), "5812", "ZA", "OTHER")
        );
        var history = new SnapshotCustomerHistory(prior, REFERENCE, CURRENCY);

        assertTrue(history.previousTransaction().isPresent());
        assertEquals(0, history.previousTransaction().get().amount().amount().compareTo(new BigDecimal("200")));
    }

    @Test
    void hasTransactedWithMerchant() {
        var customerId = new CustomerId("C1");
        var prior = List.of(
                txn(customerId, new BigDecimal("100"), REFERENCE.minusSeconds(3600), new MerchantId("M1"), "5812", "ZA", "OTHER")
        );
        var history = new SnapshotCustomerHistory(prior, REFERENCE, CURRENCY);

        assertTrue(history.hasTransactedWith(new MerchantId("M1")));
        assertFalse(history.hasTransactedWith(new MerchantId("M2")));
    }

    @Test
    void medianAmount() {
        var customerId = new CustomerId("C1");
        var prior = List.of(
                txn(customerId, new BigDecimal("100"), REFERENCE.minusSeconds(7200), new MerchantId("M1"), "5812", "ZA", "OTHER"),
                txn(customerId, new BigDecimal("200"), REFERENCE.minusSeconds(3600), new MerchantId("M2"), "5812", "ZA", "OTHER"),
                txn(customerId, new BigDecimal("300"), REFERENCE.minusSeconds(1800), new MerchantId("M3"), "5812", "ZA", "OTHER")
        );
        var history = new SnapshotCustomerHistory(prior, REFERENCE, CURRENCY);

        // Odd count - middle element
        var median = history.medianAmount(Duration.ofHours(3));
        assertTrue(median.isPresent());
        assertEquals(0, median.get().amount().compareTo(new BigDecimal("200")));

        // Even count - average of two middle
        var priorEven = List.of(
                txn(customerId, new BigDecimal("100"), REFERENCE.minusSeconds(7200), new MerchantId("M1"), "5812", "ZA", "OTHER"),
                txn(customerId, new BigDecimal("200"), REFERENCE.minusSeconds(3600), new MerchantId("M2"), "5812", "ZA", "OTHER")
        );
        var historyEven = new SnapshotCustomerHistory(priorEven, REFERENCE, CURRENCY);
        var medianEven = historyEven.medianAmount(Duration.ofHours(3));
        assertTrue(medianEven.isPresent());
        assertEquals(0, medianEven.get().amount().compareTo(new BigDecimal("150.00"))); // (100+200)/2 = 150
    }

    @Test
    void medianAmountEmpty() {
        var history = SnapshotCustomerHistory.empty(REFERENCE, CURRENCY);
        assertEquals(Optional.empty(), history.medianAmount(Duration.ofDays(1)));
    }

    @Test
    void countriesWithin() {
        var customerId = new CustomerId("C1");
        var prior = List.of(
                txn(customerId, new BigDecimal("100"), REFERENCE.minusSeconds(3600), new MerchantId("M1"), "5812", "ZA", "OTHER"),
                txn(customerId, new BigDecimal("200"), REFERENCE.minusSeconds(1800), new MerchantId("M2"), "5812", "US", "OTHER")
        );
        var history = new SnapshotCustomerHistory(prior, REFERENCE, CURRENCY);

        var countries = history.countriesWithin(Duration.ofHours(1));
        assertEquals(2, countries.size());
        assertTrue(countries.contains(new CountryCode("ZA")));
        assertTrue(countries.contains(new CountryCode("US")));
    }

    @Test
    void habitualHours() {
        var customerId = new CustomerId("C1");
        // 10:00, 11:00, 11:30 UTC
        var prior = List.of(
                txn(customerId, new BigDecimal("100"), REFERENCE.minusSeconds(7200), new MerchantId("M1"), "5812", "ZA", "OTHER"),
                txn(customerId, new BigDecimal("200"), REFERENCE.minusSeconds(3600), new MerchantId("M2"), "5812", "ZA", "OTHER"),
                txn(customerId, new BigDecimal("300"), REFERENCE.minusSeconds(1800), new MerchantId("M3"), "5812", "ZA", "OTHER")
        );
        var history = new SnapshotCustomerHistory(prior, REFERENCE, CURRENCY);

        var hours = history.habitualHours();
        assertTrue(hours.contains(10)); // REFERENCE is 12:00, minus 2h = 10:00
        assertTrue(hours.contains(11)); // minus 1h = 11:00
        assertTrue(hours.contains(11)); // minus 30m = 11:30 -> hour 11
    }

    @Test
    void constructorWithAuthAttempts() {
        var history = new SnapshotCustomerHistory(
                List.of(), REFERENCE, CURRENCY,
                List.of(new AuthAttempt(
                        new EventId(java.util.UUID.randomUUID()),
                        new CustomerId("C1"),
                        AuthEventType.LOGIN_FAILED,
                        "D1",
                        REFERENCE.minusSeconds(300)
                )),
                List.of(), List.of()
        );
        assertEquals(1, history.authAttempts().size());
        assertFalse(history.isEmpty());
    }

    @Test
    void constructorWithMerchantPrior() {
        var history = new SnapshotCustomerHistory(
                List.of(), REFERENCE, CURRENCY,
                List.of(), List.of(
                        new Transaction(
                                new TransactionId(java.util.UUID.randomUUID()), "ext", new CustomerId("C2"),
                                new Money(new BigDecimal("100"), "ZAR"), new MerchantId("M1"), "5812",
                                new CountryCode("ZA"), Channel.CARD_NOT_PRESENT, null, TransactionCategory.OTHER,
                                REFERENCE.minusSeconds(3600)
                        )
                ), List.of()
        );
        assertEquals(1, history.merchantPrior().size());
        assertFalse(history.isEmpty());
    }

    @Test
    void constructorWithDeviceUses() {
        var history = new SnapshotCustomerHistory(
                List.of(), REFERENCE, CURRENCY,
                List.of(), List.of(),
                List.of(new DeviceCustomerRef(new CustomerId("C1"), REFERENCE.minusSeconds(300)))
        );
        assertEquals(1, history.deviceUses().size());
        assertFalse(history.isEmpty());
    }

    @Test
    void constructorWithFlows() {
        var flow = new AccountFlow(
                new EventId(java.util.UUID.randomUUID()),
                new CustomerId("C1"),
                FlowType.CREDIT,
                new Money(new BigDecimal("100"), "ZAR"),
                null, null, REFERENCE.minusSeconds(300)
        );
        var history = new SnapshotCustomerHistory(
                List.of(), REFERENCE, CURRENCY,
                List.of(), List.of(), List.of(),
                List.of(flow), List.of(), List.of()
        );
        assertEquals(1, history.flows().size());
        assertFalse(history.isEmpty());
    }

    @Test
    void constructorWithMerchantFlows() {
        var flow = new AccountFlow(
                new EventId(java.util.UUID.randomUUID()),
                new CustomerId("C1"),
                FlowType.REFUND,
                new Money(new BigDecimal("100"), "ZAR"),
                new MerchantId("M1"), null, REFERENCE.minusSeconds(300)
        );
        var history = new SnapshotCustomerHistory(
                List.of(), REFERENCE, CURRENCY,
                List.of(), List.of(), List.of(),
                List.of(), List.of(flow), List.of()
        );
        assertEquals(1, history.merchantFlows().size());
        assertFalse(history.isEmpty());
    }

    @Test
    void constructorWithBeneficiarySenders() {
        var sender = new MerchantSenderRef(new CustomerId("C1"), REFERENCE.minusSeconds(300));
        var history = new SnapshotCustomerHistory(
                List.of(), REFERENCE, CURRENCY,
                List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of(sender)
        );
        assertEquals(1, history.beneficiarySenders().size());
        assertFalse(history.isEmpty());
    }

    @Test
    void isEmptyWhenAllListsEmpty() {
        var history = new SnapshotCustomerHistory(
                List.of(), REFERENCE, CURRENCY,
                List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of()
        );
        assertTrue(history.isEmpty());
    }
}
