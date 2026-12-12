package com.druzod.fraud.engine.adapter.out.persistence.adapter;

import com.druzod.fraud.engine.domain.model.FraudCaseSummary;
import com.druzod.fraud.engine.domain.model.PersistedAnalystSummary;
import com.druzod.fraud.engine.domain.port.AnalystSummaryPort;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Stores analyst copilot summaries separately from fraud decisions. */
@Repository
public class AnalystSummaryPersistenceAdapter implements AnalystSummaryPort {

    private static final ObjectMapper JSON = JsonMapper.builder().build();

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    @Transactional
    public PersistedAnalystSummary save(PersistedAnalystSummary summary) {
        entityManager.createNativeQuery("""
                        INSERT INTO analyst_summary (id, evaluation_id, provider, model, summary, generated_at)
                        VALUES (?, ?, ?, ?, CAST(? AS jsonb), ?)
                        """)
                .setParameter(1, summary.id())
                .setParameter(2, summary.evaluationId())
                .setParameter(3, summary.provider())
                .setParameter(4, summary.model())
                .setParameter(5, toJson(summary.summary()))
                .setParameter(6, Timestamp.from(summary.generatedAt()))
                .executeUpdate();
        return summary;
    }

    @Override
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public List<PersistedAnalystSummary> findByEvaluationId(UUID evaluationId) {
        java.util.List<Object[]> rows = entityManager.createNativeQuery("""
                        SELECT id, evaluation_id, provider, model, CAST(summary AS text), generated_at
                        FROM analyst_summary WHERE evaluation_id = ? ORDER BY generated_at DESC
                        """)
                .setParameter(1, evaluationId)
                .getResultList();
        var out = new ArrayList<PersistedAnalystSummary>();
        for (Object[] row : rows) {
            out.add(new PersistedAnalystSummary(
                    (UUID) row[0], (UUID) row[1], (String) row[2], (String) row[3],
                    fromJson((String) row[4]), toInstant(row[5])));
        }
        return out;
    }

    private static String toJson(FraudCaseSummary summary) {
        try {
            return JSON.writeValueAsString(summary);
        } catch (RuntimeException e) {
            throw new IllegalStateException("failed to serialise analyst summary", e);
        }
    }

    private static FraudCaseSummary fromJson(String json) {
        try {
            return JSON.readValue(json, FraudCaseSummary.class);
        } catch (RuntimeException e) {
            throw new IllegalStateException("stored analyst summary is not valid JSON", e);
        }
    }

    private static Instant toInstant(Object value) {
        if (value instanceof Instant instant) return instant;
        if (value instanceof OffsetDateTime odt) return odt.toInstant();
        if (value instanceof Timestamp ts) return ts.toInstant();
        if (value instanceof java.util.Date date) return date.toInstant();
        throw new IllegalStateException("Unexpected timestamptz type: " + value);
    }
}
