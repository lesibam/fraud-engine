package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.model.Channel;
import com.druzod.fraud.engine.domain.model.CountryCode;
import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.MerchantId;
import com.druzod.fraud.engine.domain.model.Money;
import com.druzod.fraud.engine.domain.model.Transaction;
import com.druzod.fraud.engine.domain.model.TransactionCategory;
import com.druzod.fraud.engine.domain.model.TransactionId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** AUD-01: sumWithin sums the snapshot currency only — mixed history never throws. */
class SnapshotCustomerHistoryTest {

    private static Transaction txn(String amount, String currency, Instant at) {
        return new Transaction(new TransactionId(UUID.randomUUID()), "EXT-" + UUID.randomUUID(),
                new CustomerId("CUST-1"), new Money(new BigDecimal(amount), currency),
                new MerchantId("M1"), "5812", new CountryCode("ZA"), Channel.CARD_PRESENT, null,
                TransactionCategory.OTHER, at);
    }

    @Test
    void sumWithinSkipsForeignCurrencies() {
        var now = Instant.parse("2026-12-14T10:00:00Z");
        var history = new SnapshotCustomerHistory(List.of(
                txn("100.00", "USD", now.minus(Duration.ofMinutes(5))),
                txn("30000", "ZAR", now.minus(Duration.ofMinutes(10))),
                txn("50.00", "EUR", now.minus(Duration.ofMinutes(15))),
                txn("15000", "ZAR", now.minus(Duration.ofMinutes(20)))),
                now, "ZAR");
        assertThat(history.sumWithin(Duration.ofHours(1)).amount())
                .isEqualByComparingTo(new BigDecimal("45000"));
        assertThat(history.sumWithin(Duration.ofHours(1)).currency()).isEqualTo("ZAR");
    }

    @Test
    void sumWithinSingleCurrencyUnchanged() {
        var now = Instant.parse("2026-12-14T10:00:00Z");
        var history = new SnapshotCustomerHistory(List.of(
                txn("10", "ZAR", now.minus(Duration.ofMinutes(1))),
                txn("20", "ZAR", now.minus(Duration.ofMinutes(2)))),
                now, "ZAR");
        assertThat(history.sumWithin(Duration.ofHours(1)).amount())
                .isEqualByComparingTo(new BigDecimal("30"));
    }
}
