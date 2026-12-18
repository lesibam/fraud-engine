package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.model.AuthAttempt;
import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.DeviceCustomerRef;
import com.druzod.fraud.engine.domain.model.MerchantId;
import com.druzod.fraud.engine.domain.model.Transaction;
import com.druzod.fraud.engine.domain.model.TransactionId;
import com.druzod.fraud.engine.domain.port.AuthAttemptPort;
import com.druzod.fraud.engine.domain.port.TransactionRepositoryPort;
import com.druzod.fraud.engine.domain.rule.Signal;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Loads history ONCE per evaluation covering only the union of required signals (D2).
 * Stateless rules (empty union) perform zero history queries. Windows are capped by
 * {@code maxLookback} and the snapshot by {@code maxTransactions} (newest kept).
 *
 * <p>Phase B: AUTH_EVENTS loads auth attempts, MERCHANT_GLOBAL_STATS loads the subject
 * merchant's cross-customer priors, DEVICE_NETWORK loads device uses — each only when
 * requested, each capped by {@code maxTransactions} newest. The 5-arg form (no subject
 * merchant/device) leaves the cross-customer loads empty.</p>
 */
public final class HistoryLoaderImpl implements HistoryLoader {

    private static final Set<Signal> CUSTOMER_SIGNALS = Set.of(
            Signal.RECENT_TRANSACTIONS, Signal.MERCHANT_HISTORY,
            Signal.BASELINE_STATS, Signal.LAST_LOCATION);

    private final TransactionRepositoryPort transactions;
    private final AuthAttemptPort authAttempts;
    private final com.druzod.fraud.engine.domain.port.AccountFlowPort accountFlows;
    private final Duration maxLookback;
    private final int maxTransactions;

    public HistoryLoaderImpl(TransactionRepositoryPort transactions, Duration maxLookback, int maxTransactions) {
        this(transactions, null, null, maxLookback, maxTransactions);
    }

    public HistoryLoaderImpl(TransactionRepositoryPort transactions, AuthAttemptPort authAttempts,
                             Duration maxLookback, int maxTransactions) {
        this(transactions, authAttempts, null, maxLookback, maxTransactions);
    }

    public HistoryLoaderImpl(TransactionRepositoryPort transactions, AuthAttemptPort authAttempts,
                             com.druzod.fraud.engine.domain.port.AccountFlowPort accountFlows,
                             Duration maxLookback, int maxTransactions) {
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.authAttempts = authAttempts; // nullable: auth signal then loads empty (test doubles)
        this.accountFlows = accountFlows; // nullable: flow signal then loads empty (test doubles)
        this.maxLookback = Objects.requireNonNull(maxLookback, "maxLookback");
        this.maxTransactions = maxTransactions;
    }

    @Override
    public SnapshotCustomerHistory load(CustomerId customerId, Instant occurredAt, Set<Signal> signals,
                                        TransactionId subjectTransactionId, String subjectCurrency) {
        return loadInternal(customerId, occurredAt, signals, subjectTransactionId, subjectCurrency, null, null);
    }

    @Override
    public SnapshotCustomerHistory load(Transaction subject, Set<Signal> signals) {
        return loadInternal(subject.customerId(), subject.occurredAt(), signals, subject.id(),
                subject.amount().currency(), subject.merchantId(), subject.deviceId());
    }

    private SnapshotCustomerHistory loadInternal(CustomerId customerId, Instant occurredAt, Set<Signal> signals,
                                                 TransactionId subjectTransactionId, String subjectCurrency,
                                                 MerchantId subjectMerchant, String subjectDevice) {
        if (signals == null || signals.isEmpty()) {
            return SnapshotCustomerHistory.empty(occurredAt, subjectCurrency);
        }
        Instant from = occurredAt.minus(maxLookback);

        List<Transaction> prior = List.of();
        if (signals.stream().anyMatch(CUSTOMER_SIGNALS::contains)) {
            // QA-D7: push newest-maxTransactions (DESC+LIMIT, index-aligned) into the query
            // instead of materialising the whole window; semantics unchanged — subject
            // excluded, nothing after occurredAt, newest kept, ascending order.
            prior = transactions.findHistoryBefore(
                    customerId, from, occurredAt, subjectTransactionId, maxTransactions);
        }

        List<AuthAttempt> auth = List.of();
        if (signals.contains(Signal.AUTH_EVENTS) && authAttempts != null) {
            auth = authAttempts.findByCustomerBetween(customerId, from, occurredAt, maxTransactions);
        }

        List<Transaction> merchantPrior = List.of();
        if (signals.contains(Signal.MERCHANT_GLOBAL_STATS) && subjectMerchant != null) {
            merchantPrior = transactions.findByMerchantBetween(
                    subjectMerchant, from, occurredAt, maxTransactions);
        }

        List<DeviceCustomerRef> deviceUses = List.of();
        if (signals.contains(Signal.DEVICE_NETWORK) && subjectDevice != null && !subjectDevice.isBlank()) {
            deviceUses = transactions.findCustomerIdsByDevice(subjectDevice, from, occurredAt);
        }

        List<com.druzod.fraud.engine.domain.model.AccountFlow> flows = List.of();
        List<com.druzod.fraud.engine.domain.model.AccountFlow> merchantFlows = List.of();
        if (signals.contains(Signal.ACCOUNT_FLOWS) && accountFlows != null) {
            flows = accountFlows.findByCustomerBetween(customerId, from, occurredAt, maxTransactions);
            if (subjectMerchant != null) {
                merchantFlows = accountFlows.findByMerchantBetween(subjectMerchant, from, occurredAt, maxTransactions);
            }
        }

        List<com.druzod.fraud.engine.domain.model.MerchantSenderRef> senders = List.of();
        if (signals.contains(Signal.BENEFICIARY_NETWORK) && subjectMerchant != null) {
            senders = transactions.findSendersByMerchantBetween(subjectMerchant, from, occurredAt);
        }

        return new SnapshotCustomerHistory(prior, occurredAt, subjectCurrency, auth, merchantPrior, deviceUses,
                flows, merchantFlows, senders);
    }
}
