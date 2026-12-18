package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.model.CountryCode;
import com.druzod.fraud.engine.domain.model.MerchantId;
import com.druzod.fraud.engine.domain.model.Money;
import com.druzod.fraud.engine.domain.model.Transaction;
import com.druzod.fraud.engine.domain.rule.CustomerHistory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Immutable in-memory {@link CustomerHistory}. All windows are measured backwards from the
 * subject transaction's occurredAt (D5). The subject transaction is excluded by the loader.
 * "Local hours" are computed in UTC — transactions carry no timezone (documented limitation).
 */
public final class SnapshotCustomerHistory implements CustomerHistory {

    private final List<Transaction> prior; // occurredAt ascending, != subject, not after reference
    private final Instant reference;
    private final String currency;
    private final List<com.druzod.fraud.engine.domain.model.AuthAttempt> authAttempts;
    private final List<Transaction> merchantPrior;
    private final List<com.druzod.fraud.engine.domain.model.DeviceCustomerRef> deviceUses;
    private final List<com.druzod.fraud.engine.domain.model.AccountFlow> flows;
    private final List<com.druzod.fraud.engine.domain.model.AccountFlow> merchantFlows;
    private final List<com.druzod.fraud.engine.domain.model.MerchantSenderRef> beneficiarySenders;

    public SnapshotCustomerHistory(List<Transaction> prior, Instant reference, String currency) {
        this(prior, reference, currency, List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
    }

    public SnapshotCustomerHistory(List<Transaction> prior, Instant reference, String currency,
                                   List<com.druzod.fraud.engine.domain.model.AuthAttempt> authAttempts,
                                   List<Transaction> merchantPrior,
                                   List<com.druzod.fraud.engine.domain.model.DeviceCustomerRef> deviceUses) {
        this(prior, reference, currency, authAttempts, merchantPrior, deviceUses, List.of(), List.of(), List.of());
    }

    public SnapshotCustomerHistory(List<Transaction> prior, Instant reference, String currency,
                                   List<com.druzod.fraud.engine.domain.model.AuthAttempt> authAttempts,
                                   List<Transaction> merchantPrior,
                                   List<com.druzod.fraud.engine.domain.model.DeviceCustomerRef> deviceUses,
                                   List<com.druzod.fraud.engine.domain.model.AccountFlow> flows,
                                   List<com.druzod.fraud.engine.domain.model.AccountFlow> merchantFlows,
                                   List<com.druzod.fraud.engine.domain.model.MerchantSenderRef> beneficiarySenders) {
        this.reference = reference;
        this.currency = currency == null ? "XXX" : currency;
        var copy = prior.stream()
                .filter(t -> !t.occurredAt().isAfter(reference))
                .sorted(Comparator.comparing(Transaction::occurredAt))
                .toList();
        this.prior = Collections.unmodifiableList(copy);
        this.authAttempts = Collections.unmodifiableList(authAttempts.stream()
                .filter(a -> !a.occurredAt().isAfter(reference))
                .sorted(Comparator.comparing(com.druzod.fraud.engine.domain.model.AuthAttempt::occurredAt))
                .toList());
        this.merchantPrior = Collections.unmodifiableList(merchantPrior.stream()
                .filter(t -> !t.occurredAt().isAfter(reference))
                .sorted(Comparator.comparing(Transaction::occurredAt))
                .toList());
        this.deviceUses = Collections.unmodifiableList(deviceUses.stream()
                .filter(d -> !d.occurredAt().isAfter(reference))
                .toList());
        this.flows = Collections.unmodifiableList(flows.stream()
                .filter(f -> !f.occurredAt().isAfter(reference))
                .sorted(Comparator.comparing(com.druzod.fraud.engine.domain.model.AccountFlow::occurredAt))
                .toList());
        this.merchantFlows = Collections.unmodifiableList(merchantFlows.stream()
                .filter(f -> !f.occurredAt().isAfter(reference))
                .sorted(Comparator.comparing(com.druzod.fraud.engine.domain.model.AccountFlow::occurredAt))
                .toList());
        this.beneficiarySenders = Collections.unmodifiableList(beneficiarySenders.stream()
                .filter(s -> !s.occurredAt().isAfter(reference))
                .toList());
    }

    @Override
    public List<com.druzod.fraud.engine.domain.model.AccountFlow> flows() {
        return flows;
    }

    @Override
    public List<com.druzod.fraud.engine.domain.model.AccountFlow> merchantFlows() {
        return merchantFlows;
    }

    @Override
    public java.util.List<com.druzod.fraud.engine.domain.model.MerchantSenderRef> beneficiarySenders() {
        return beneficiarySenders;
    }

    @Override
    public List<com.druzod.fraud.engine.domain.model.AuthAttempt> authAttempts() {
        return authAttempts;
    }

    @Override
    public List<Transaction> merchantPrior() {
        return merchantPrior;
    }

    @Override
    public java.util.List<com.druzod.fraud.engine.domain.model.DeviceCustomerRef> deviceUses() {
        return deviceUses;
    }

    public static SnapshotCustomerHistory empty(Instant reference, String currency) {
        return new SnapshotCustomerHistory(List.of(), reference, currency);
    }

    @Override
    public List<Transaction> within(Duration window) {
        Instant from = reference.minus(window);
        return prior.stream()
                .filter(t -> !t.occurredAt().isBefore(from))
                .toList();
    }

    @Override
    public long countWithin(Duration window) {
        return within(window).size();
    }

    @Override
    public Money sumWithin(Duration window) {
        // AUD-01: sum only the snapshot currency. Mixed-currency history must not
        // error the calling rule forever (multi-currency customers are exactly the
        // population velocity rules exist for); other currencies are simply not
        // counted — no FX conversion is attempted or implied.
        BigDecimal total = BigDecimal.ZERO;
        for (Transaction t : within(window)) {
            if (t.amount().currency().equals(currency)) {
                total = total.add(t.amount().amount());
            }
        }
        return new Money(total, currency);
    }

    @Override
    public Optional<Transaction> previousTransaction() {
        return prior.isEmpty() ? Optional.empty() : Optional.of(prior.get(prior.size() - 1));
    }

    @Override
    public boolean hasTransactedWith(MerchantId merchantId) {
        return prior.stream().anyMatch(t -> t.merchantId().equals(merchantId));
    }

    @Override
    public Optional<Money> medianAmount(Duration window) {
        var amounts = within(window).stream()
                .filter(t -> t.amount().currency().equals(currency))
                .map(t -> t.amount().amount())
                .sorted()
                .toList();
        if (amounts.isEmpty()) {
            return Optional.empty();
        }
        int mid = amounts.size() / 2;
        BigDecimal median = amounts.size() % 2 == 1
                ? amounts.get(mid)
                : amounts.get(mid - 1).add(amounts.get(mid)).divide(BigDecimal.valueOf(2), 4, RoundingMode.HALF_UP);
        return Optional.of(new Money(median, currency));
    }

    @Override
    public Set<CountryCode> countriesWithin(Duration window) {
        return within(window).stream().map(Transaction::country).collect(Collectors.toCollection(TreeSet::new));
    }

    @Override
    public Set<Integer> habitualHours() {
        return prior.stream()
                .map(t -> t.occurredAt().atOffset(ZoneOffset.UTC).getHour())
                .collect(Collectors.toCollection(TreeSet::new));
    }

    @Override
    public boolean isEmpty() {
        return prior.isEmpty() && authAttempts.isEmpty() && merchantPrior.isEmpty() && deviceUses.isEmpty()
                && flows.isEmpty() && merchantFlows.isEmpty() && beneficiarySenders.isEmpty();
    }
}
