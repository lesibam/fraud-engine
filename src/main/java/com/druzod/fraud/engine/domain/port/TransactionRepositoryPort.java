package com.druzod.fraud.engine.domain.port;

import com.druzod.fraud.engine.domain.model.CustomerId;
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

    /** Replay paging: ids with occurredAt in [from,to], ordered by id ascending, strictly after {@code afterId} (null = from start), capped at {@code limit}. */
    List<TransactionId> findIdsOccurredBetween(Instant from, Instant to, int limit, TransactionId afterId);
}
