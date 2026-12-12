package com.druzod.fraud.engine.domain.rules;

import com.druzod.fraud.engine.domain.model.Channel;
import com.druzod.fraud.engine.domain.model.CountryCode;
import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.MerchantId;
import com.druzod.fraud.engine.domain.model.Money;
import com.druzod.fraud.engine.domain.model.Transaction;
import com.druzod.fraud.engine.domain.model.TransactionCategory;
import com.druzod.fraud.engine.domain.model.TransactionId;
import com.druzod.fraud.engine.domain.rule.RuleContext;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/** Shared hand-built fixtures for rule tests. */
final class RuleTestSupport {

    static final Instant NOW = Instant.parse("2026-12-11T12:00:00Z");
    private static final AtomicLong SEQ = new AtomicLong();

    private RuleTestSupport() {}

    static Transaction txn(String amount, String currency, String merchant, String mcc,
                             String country, Instant occurredAt) {
        long n = SEQ.incrementAndGet();
        return new Transaction(
                new TransactionId(UUID.fromString("0193f2a1-7c4e-7a3b-9f21-1d4c8e6b2a%02d".formatted(90 + (n % 9)))),
                "TXN-" + n,
                new CustomerId("CUST-00042"),
                new Money(new BigDecimal(amount), currency),
                new MerchantId(merchant),
                mcc,
                new CountryCode(country),
                Channel.CARD_NOT_PRESENT,
                null,
                TransactionCategory.OTHER,
                occurredAt);
    }

    static Transaction subject(String amount, String currency) {
        return txn(amount, currency, "MER-100", "5812", "ZA", NOW);
    }

    static Transaction subject(String amount, String currency, String merchant, String mcc, String country) {
        return txn(amount, currency, merchant, mcc, country, NOW);
    }

    static Transaction historyTxn(String amount, String currency, Instant at) {
        return txn(amount, currency, "MER-100", "5812", "ZA", at);
    }

    static Transaction historyTxn(String amount, String currency, String merchant, String country, Instant at) {
        return txn(amount, currency, merchant, "5812", country, at);
    }

    static RuleContext ctx(Transaction subject, StubRuleParameters params, StubCustomerHistory history) {
        return new RuleContext(subject, params, history);
    }
}
