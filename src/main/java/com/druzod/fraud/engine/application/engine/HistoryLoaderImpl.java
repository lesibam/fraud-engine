package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.TransactionId;
import com.druzod.fraud.engine.domain.port.TransactionRepositoryPort;
import com.druzod.fraud.engine.domain.rule.Signal;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;

/**
 * Loads history ONCE per evaluation covering only the union of required signals (D2).
 * Stateless rules (empty union) perform zero history queries. Windows are capped by
 * {@code maxLookback} and the snapshot by {@code maxTransactions} (newest kept).
 */
public final class HistoryLoaderImpl implements HistoryLoader {

    private final TransactionRepositoryPort transactions;
    private final Duration maxLookback;
    private final int maxTransactions;

    public HistoryLoaderImpl(TransactionRepositoryPort transactions, Duration maxLookback, int maxTransactions) {
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.maxLookback = Objects.requireNonNull(maxLookback, "maxLookback");
        this.maxTransactions = maxTransactions;
    }

    @Override
    public SnapshotCustomerHistory load(CustomerId customerId, Instant occurredAt, Set<Signal> signals,
                                        TransactionId subjectTransactionId, String subjectCurrency) {
        if (signals == null || signals.isEmpty()) {
            return SnapshotCustomerHistory.empty(occurredAt, subjectCurrency);
        }
        Instant from = occurredAt.minus(maxLookback);
        // QA-D7: push newest-maxTransactions (DESC+LIMIT, index-aligned) into the query
        // instead of materialising the whole window; semantics unchanged — subject
        // excluded, nothing after occurredAt, newest kept, ascending order.
        var prior = transactions.findHistoryBefore(
                customerId, from, occurredAt, subjectTransactionId, maxTransactions);
        return new SnapshotCustomerHistory(prior, occurredAt, subjectCurrency);
    }
}
