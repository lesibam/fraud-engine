package com.druzod.fraud.engine.domain.rules;

import com.druzod.fraud.engine.domain.model.CountryCode;
import com.druzod.fraud.engine.domain.model.MerchantId;
import com.druzod.fraud.engine.domain.model.Money;
import com.druzod.fraud.engine.domain.model.Transaction;
import com.druzod.fraud.engine.domain.rule.CustomerHistory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** Hand-built in-memory history. Windows measured backwards from the subject instant. */
final class StubCustomerHistory implements CustomerHistory {

    private final List<Transaction> transactions;
    private final Instant subjectAt;
    private final String fallbackCurrency;
    private final Set<Integer> habitualHours;
    private final List<com.druzod.fraud.engine.domain.model.MerchantSenderRef> beneficiarySenders;

    StubCustomerHistory(Instant subjectAt, String fallbackCurrency, List<Transaction> transactions) {
        this(subjectAt, fallbackCurrency, transactions, Set.of(), List.of());
    }

    StubCustomerHistory(Instant subjectAt, String fallbackCurrency, List<Transaction> transactions,
                          Set<Integer> habitualHours,
                          List<com.druzod.fraud.engine.domain.model.MerchantSenderRef> beneficiarySenders) {
        this.subjectAt = subjectAt;
        this.fallbackCurrency = fallbackCurrency;
        this.transactions = List.copyOf(transactions);
        this.habitualHours = Set.copyOf(habitualHours);
        this.beneficiarySenders = List.copyOf(beneficiarySenders);
    }

    static StubCustomerHistory empty(Instant subjectAt) {
        return new StubCustomerHistory(subjectAt, "ZAR", List.of());
    }

    static StubCustomerHistory of(Instant subjectAt, Transaction... txns) {
        String currency = txns.length > 0 ? txns[0].amount().currency() : "ZAR";
        return new StubCustomerHistory(subjectAt, currency, List.of(txns));
    }

    static StubCustomerHistory withSignals(Instant subjectAt, Set<Integer> habitualHours,
                                           List<com.druzod.fraud.engine.domain.model.MerchantSenderRef> senders) {
        return new StubCustomerHistory(subjectAt, "ZAR", List.of(), habitualHours, senders);
    }

    @Override public List<Transaction> within(Duration window) {
        Instant from = subjectAt.minus(window);
        return transactions.stream()
                .filter(t -> !t.occurredAt().isBefore(from) && t.occurredAt().isBefore(subjectAt))
                .toList();
    }

    @Override public long countWithin(Duration window) { return within(window).size(); }

    @Override public Money sumWithin(Duration window) {
        // Mirrors SnapshotCustomerHistory (AUD-01): sum the fallback (snapshot)
        // currency only; other currencies are skipped, never an error.
        return within(window).stream()
                .map(Transaction::amount)
                .filter(m -> m.currency().equals(fallbackCurrency))
                .reduce(Money::plus)
                .orElseGet(() -> new Money(BigDecimal.ZERO, fallbackCurrency));
    }

    @Override public Optional<Transaction> previousTransaction() {
        return transactions.stream().max(Comparator.comparing(Transaction::occurredAt));
    }

    @Override public boolean hasTransactedWith(MerchantId merchantId) {
        return transactions.stream().anyMatch(t -> t.merchantId().equals(merchantId));
    }

    @Override public Optional<Money> medianAmount(Duration window) {
        List<Money> amounts = within(window).stream().map(Transaction::amount)
                .sorted(Comparator.comparing(Money::amount)).toList();
        if (amounts.isEmpty()) return Optional.empty();
        int mid = amounts.size() / 2;
        if (amounts.size() % 2 == 1) return Optional.of(amounts.get(mid));
        Money lo = amounts.get(mid - 1), hi = amounts.get(mid);
        BigDecimal avg = lo.amount().add(hi.amount()).divide(new BigDecimal("2"), 4, RoundingMode.HALF_UP);
        return Optional.of(new Money(avg, lo.currency()));
    }

    @Override public Set<CountryCode> countriesWithin(Duration window) {
        return within(window).stream().map(Transaction::country).collect(Collectors.toSet());
    }

    @Override public Set<Integer> habitualHours() { return habitualHours; }

    @Override public List<com.druzod.fraud.engine.domain.model.MerchantSenderRef> beneficiarySenders() {
        return beneficiarySenders;
    }

    @Override public boolean isEmpty() { return transactions.isEmpty(); }
}
