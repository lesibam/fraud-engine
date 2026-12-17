package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.model.Channel;
import com.druzod.fraud.engine.domain.model.CountryCode;
import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.MerchantId;
import com.druzod.fraud.engine.domain.model.Money;
import com.druzod.fraud.engine.domain.model.Transaction;
import com.druzod.fraud.engine.domain.model.TransactionCategory;
import com.druzod.fraud.engine.domain.model.TransactionId;
import com.druzod.fraud.engine.domain.port.TransactionRepositoryPort;
import com.druzod.fraud.engine.domain.rule.Signal;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * QA-D7: the loader must request only the newest {@code maxTransactions} prior rows
 * (subject excluded, nothing after the subject instant) via the index-aligned
 * {@code findHistoryBefore} port method, with results identical to the old
 * load-window-then-truncate semantics.
 */
class HistoryLoaderImplTest {

    static Transaction txn(Instant at) {
        return new Transaction(new TransactionId(UUID.randomUUID()), "EXT-" + UUID.randomUUID(),
                new CustomerId("CUST-1"), new Money(new BigDecimal("10.0000"), "ZAR"),
                new MerchantId("M1"), "5812", new CountryCode("ZA"), Channel.CARD_PRESENT, null,
                TransactionCategory.OTHER, at);
    }

    /** Fake that only implements the legacy window method — exercises the port default. */
    static class WindowFake implements TransactionRepositoryPort {
        final List<Transaction> rows = new ArrayList<>();
        @Override public boolean saveIfAbsent(Transaction t) { rows.add(t); return true; }
        @Override public Optional<Transaction> findById(TransactionId id) {
            return rows.stream().filter(t -> t.id().equals(id)).findFirst();
        }
        @Override public List<Transaction> findForCustomerBetween(CustomerId c, Instant from, Instant to) {
            return rows.stream()
                    .filter(t -> t.customerId().equals(c))
                    .filter(t -> !t.occurredAt().isBefore(from) && t.occurredAt().isBefore(to))
                    .toList();
        }
        @Override public List<TransactionId> findIdsOccurredBetween(Instant f, Instant t, int l, TransactionId a) {
            return List.of();
        }
    }

    @Test
    void keepsNewestNExcludesSubjectAndFutureAscending() {
        var fake = new WindowFake();
        var base = Instant.parse("2026-12-10T10:00:00Z");
        List<Transaction> all = new ArrayList<>();
        for (int i = 0; i < 10; i++) all.add(txn(base.plus(Duration.ofHours(i))));
        var subject = all.get(9);
        var future = txn(base.plus(Duration.ofHours(20)));
        fake.rows.addAll(all);
        fake.rows.add(future);

        var loader = new HistoryLoaderImpl(fake, Duration.ofDays(30), 3);
        var history = loader.load(new CustomerId("CUST-1"), subject.occurredAt(),
                Set.of(Signal.RECENT_TRANSACTIONS), subject.id(), "ZAR");

        // Newest 3 prior (hours 6,7,8), ascending — same as old truncate semantics.
        assertThat(history.within(Duration.ofDays(31))).extracting(Transaction::occurredAt)
                .containsExactly(base.plus(Duration.ofHours(6)), base.plus(Duration.ofHours(7)),
                        base.plus(Duration.ofHours(8)));
    }

    @Test
    void loaderPushesLimitWindowAndExclusionIntoPortCall() {
        var fake = new WindowFake() {
            Instant seenFrom, seenTo;
            TransactionId seenExclude;
            int seenLimit = -1;
            @Override public List<Transaction> findHistoryBefore(CustomerId c, Instant from, Instant to,
                                                                 TransactionId exclude, int limit) {
                seenFrom = from; seenTo = to; seenExclude = exclude; seenLimit = limit;
                return super.findHistoryBefore(c, from, to, exclude, limit);
            }
        };
        var at = Instant.parse("2026-12-10T10:00:00Z");
        var row = txn(at.minus(Duration.ofHours(1)));
        fake.rows.add(row);
        var subjectId = new TransactionId(UUID.randomUUID());

        var loader = new HistoryLoaderImpl(fake, Duration.ofDays(30), 1000);
        loader.load(new CustomerId("CUST-1"), at, Set.of(Signal.RECENT_TRANSACTIONS), subjectId, "ZAR");

        assertThat(fake.seenFrom).isEqualTo(at.minus(Duration.ofDays(30)));
        assertThat(fake.seenTo).isEqualTo(at);
        assertThat(fake.seenExclude).isEqualTo(subjectId);
        assertThat(fake.seenLimit).isEqualTo(1000);
    }

    @Test
    void portDefaultsForCrossCustomerSignalsAreEmptyOnTestDoubles() {
        // TransactionRepositoryPort default methods (Phase B2) — fake inherits them.
        var fake = new WindowFake();
        assertThat(fake.findByMerchantBetween(new com.druzod.fraud.engine.domain.model.MerchantId("M1"),
                Instant.parse("2026-12-10T00:00:00Z"), Instant.parse("2026-12-11T00:00:00Z"), 10)).isEmpty();
        assertThat(fake.findCustomerIdsByDevice("dev-1",
                Instant.parse("2026-12-10T00:00:00Z"), Instant.parse("2026-12-11T00:00:00Z"))).isEmpty();
    }

    @Test
    void emptySignalsPerformsNoQuery() {
        var fake = new WindowFake();
        fake.rows.add(txn(Instant.parse("2026-12-10T09:00:00Z")));
        var loader = new HistoryLoaderImpl(fake, Duration.ofDays(30), 1000);
        var history = loader.load(new CustomerId("CUST-1"), Instant.parse("2026-12-10T10:00:00Z"),
                Set.of(), new TransactionId(UUID.randomUUID()), "ZAR");
        assertThat(history.within(Duration.ofDays(31))).isEmpty();
    }
}
