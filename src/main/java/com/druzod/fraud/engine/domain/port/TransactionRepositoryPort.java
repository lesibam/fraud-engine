package com.druzod.fraud.engine.domain.port;

import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.DeviceCustomerRef;
import com.druzod.fraud.engine.domain.model.MerchantId;
import com.druzod.fraud.engine.domain.model.Transaction;
import com.druzod.fraud.engine.domain.model.TransactionId;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Persistence port for transactions. Implementations live in adapter.out.persistence. */
public interface TransactionRepositoryPort {
    /** @return true if inserted, false if externalId already present. Must not throw on conflict. Atomic (ON CONFLICT). */
    boolean saveIfAbsent(Transaction transaction);

    Optional<Transaction> findById(TransactionId id);

    List<Transaction> findForCustomerBetween(CustomerId customerId, Instant fromInclusive, Instant toExclusive);

    /**
     * QA-D7: newest {@code limit} transactions for a customer with
     * {@code fromInclusive <= occurredAt <= toInclusive}, excluding {@code excludeId}
     * (null excludes nothing), returned in <b>ascending</b> chronological order.
     * Semantics identical to loading the whole window, filtering out the excluded
     * transaction and any rows after {@code toInclusive}, then keeping the newest
     * {@code limit} — but implementations should push the DESC+LIMIT into the query
     * so the {@code (customer_id, occurred_at DESC)} index serves it without
     * materialising the customer's entire window. A non-positive limit returns empty.
     * The default implementation (for non-JPA test doubles) emulates this from
     * {@link #findForCustomerBetween}.
     */
    default List<Transaction> findHistoryBefore(CustomerId customerId, Instant fromInclusive,
                                                Instant toInclusive, TransactionId excludeId, int limit) {
        if (limit < 1) {
            return List.of();
        }
        var prior = findForCustomerBetween(customerId, fromInclusive, toInclusive.plusMillis(1)).stream()
                .filter(t -> excludeId == null || !t.id().equals(excludeId))
                .filter(t -> !t.occurredAt().isAfter(toInclusive))
                .sorted(java.util.Comparator.comparing(Transaction::occurredAt))
                .toList();
        return prior.size() > limit ? prior.subList(prior.size() - limit, prior.size()) : prior;
    }

    /** Replay paging: ids with occurredAt in [from,to], ordered by id ascending, strictly after {@code afterId} (null = from start), capped at {@code limit}. */
    List<TransactionId> findIdsOccurredBetween(Instant from, Instant to, int limit, TransactionId afterId);

    /**
     * Phase B2: newest {@code limit} transactions for a merchant (ALL customers) with
     * {@code fromInclusive <= occurredAt <= toInclusive}, ascending order. The JPA
     * adapter pushes DESC+LIMIT into the query. Default (test doubles): empty.
     */
    default List<Transaction> findByMerchantBetween(MerchantId merchantId, Instant fromInclusive,
                                                    Instant toInclusive, int limit) {
        return List.of();
    }

    /**
     * Phase B2: (customer, occurredAt) for uses of {@code deviceId} in the window —
     * one ref per transaction row (callers dedupe/count distinct customers as needed).
     * Default (test doubles): empty.
     */
    default List<DeviceCustomerRef> findCustomerIdsByDevice(String deviceId, Instant fromInclusive,
                                                            Instant toInclusive) {
        return List.of();
    }

    /**
     * Phase D: (customer, occurredAt) for transactions at a merchant in the window,
     * one ref per transaction row (newest 1000 kept by the JPA adapter).
     * Default (test doubles): empty.
     */
    default List<com.druzod.fraud.engine.domain.model.MerchantSenderRef> findSendersByMerchantBetween(
            MerchantId merchantId, Instant fromInclusive, Instant toInclusive) {
        return List.of();
    }
}
