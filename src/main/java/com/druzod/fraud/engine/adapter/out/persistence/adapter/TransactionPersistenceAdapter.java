package com.druzod.fraud.engine.adapter.out.persistence.adapter;

import com.druzod.fraud.engine.adapter.out.persistence.mapper.PersistenceMapper;
import com.druzod.fraud.engine.adapter.out.persistence.repository.TransactionJpaRepository;
import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.Transaction;
import com.druzod.fraud.engine.domain.model.TransactionId;
import com.druzod.fraud.engine.domain.port.TransactionRepositoryPort;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** {@link TransactionRepositoryPort} backed by Postgres. {@code saveIfAbsent} is a single atomic
 *  {@code INSERT ... ON CONFLICT (external_id) DO NOTHING} — never select-then-insert (that races). */
@Repository
public class TransactionPersistenceAdapter implements TransactionRepositoryPort {

    private final TransactionJpaRepository repository;

    @PersistenceContext
    private EntityManager entityManager;

    public TransactionPersistenceAdapter(TransactionJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    @Transactional
    public boolean saveIfAbsent(Transaction transaction) {
        int inserted = entityManager.createNativeQuery("""
                        INSERT INTO "transaction"
                            (id, external_id, customer_id, amount, currency, merchant_id,
                             merchant_category_code, country, channel, device_id, category, occurred_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        ON CONFLICT (external_id) DO NOTHING
                        """)
                .setParameter(1, transaction.id().value())
                .setParameter(2, transaction.externalId())
                .setParameter(3, transaction.customerId().value())
                .setParameter(4, transaction.amount().amount())
                .setParameter(5, transaction.amount().currency())
                .setParameter(6, transaction.merchantId().value())
                .setParameter(7, transaction.merchantCategoryCode())
                .setParameter(8, transaction.country().value())
                .setParameter(9, transaction.channel().name())
                .setParameter(10, transaction.deviceId())
                .setParameter(11, transaction.category().name())
                .setParameter(12, Timestamp.from(transaction.occurredAt()))
                .executeUpdate();
        return inserted == 1;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Transaction> findById(TransactionId id) {
        return repository.findById(id.value()).map(PersistenceMapper::toDomain);
    }

    /**
     * QA-D7: DESC + LIMIT served by {@code idx_transaction_customer_occurred}
     * (planner picks that index or the occurred_at index by customer density);
     * results are reversed in memory to the port's ascending contract. This avoids
     * fetching/sorting the customer's whole lookback window (measured: 306 ms /
     * 12,499 rows ASC vs ~10 ms for DESC LIMIT 1000 on the dev dataset).
     */
    @Override
    @Transactional(readOnly = true)
    public List<Transaction> findHistoryBefore(CustomerId customerId, Instant fromInclusive,
                                               Instant toInclusive, TransactionId excludeId, int limit) {
        if (limit < 1) {
            return List.of();
        }
        String jpql = """
                SELECT t FROM TransactionEntity t
                WHERE t.customerId = :customerId
                  AND t.occurredAt >= :fromInclusive
                  AND t.occurredAt <= :toInclusive
                """;
        if (excludeId != null) {
            jpql += " AND t.id <> :excludeId\n";
        }
        jpql += " ORDER BY t.occurredAt DESC";
        var query = entityManager.createQuery(jpql,
                        com.druzod.fraud.engine.adapter.out.persistence.entity.TransactionEntity.class)
                .setParameter("customerId", customerId.value())
                .setParameter("fromInclusive", fromInclusive)
                .setParameter("toInclusive", toInclusive)
                .setMaxResults(limit);
        if (excludeId != null) {
            query.setParameter("excludeId", excludeId.value());
        }
        var newestFirst = query.getResultList();
        java.util.Collections.reverse(newestFirst);
        return newestFirst.stream().map(PersistenceMapper::toDomain).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<Transaction> findForCustomerBetween(CustomerId customerId, Instant fromInclusive, Instant toExclusive) {
        return repository
                .findByCustomerIdAndOccurredAtGreaterThanEqualAndOccurredAtLessThanOrderByOccurredAtAsc(
                        customerId.value(), fromInclusive, toExclusive)
                .stream().map(PersistenceMapper::toDomain).toList();
    }

    /**
     * Ids with {@code occurred_at} in {@code [from, to]} (both inclusive), ordered by id ascending,
     * strictly after {@code afterId} (null = from the start), capped at {@code limit}.
     * A non-positive limit is treated as 1 is NOT done — it returns an empty list.
     */
    @Override
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public List<TransactionId> findIdsOccurredBetween(Instant from, Instant to, int limit, TransactionId afterId) {
        if (limit < 1) {
            return List.of();
        }
        String sql = """
                SELECT t.id FROM "transaction" t
                WHERE t.occurred_at >= :from AND t.occurred_at <= :to
                """;
        if (afterId != null) {
            sql += " AND t.id > :afterId";
        }
        sql += " ORDER BY t.id ASC";
        var query = entityManager.createNativeQuery(sql)
                .setParameter("from", Timestamp.from(from))
                .setParameter("to", Timestamp.from(to))
                .setMaxResults(limit);
        if (afterId != null) {
            query.setParameter("afterId", afterId.value());
        }
        List<UUID> ids = (List<UUID>) query.getResultList();
        return ids.stream().map(TransactionId::new).toList();
    }
}
