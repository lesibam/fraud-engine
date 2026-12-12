package com.druzod.fraud.engine.adapter.out.persistence.adapter;

import com.druzod.fraud.engine.domain.model.EventId;
import com.druzod.fraud.engine.domain.port.ProcessedEventPort;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** {@link ProcessedEventPort} backed by Postgres (D4). The PK on {@code event_id} is the whole
 *  idempotency mechanism: a single atomic {@code INSERT ... ON CONFLICT (event_id) DO NOTHING}. */
@Repository
public class ProcessedEventPersistenceAdapter implements ProcessedEventPort {

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    @Transactional
    public boolean claim(EventId eventId, String topic, int partition, long offset) {
        int inserted = entityManager.createNativeQuery("""
                        INSERT INTO processed_event (event_id, topic, partition, kafka_offset)
                        VALUES (?, ?, ?, ?)
                        ON CONFLICT (event_id) DO NOTHING
                        """)
                .setParameter(1, eventId.value())
                .setParameter(2, topic)
                .setParameter(3, partition)
                .setParameter(4, offset)
                .executeUpdate();
        return inserted == 1;
    }
}
