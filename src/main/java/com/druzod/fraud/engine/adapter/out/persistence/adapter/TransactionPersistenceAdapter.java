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
