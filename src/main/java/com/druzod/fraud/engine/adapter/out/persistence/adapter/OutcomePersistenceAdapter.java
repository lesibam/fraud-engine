package com.druzod.fraud.engine.adapter.out.persistence.adapter;

import com.druzod.fraud.engine.domain.model.EvaluationOutcome;
import com.druzod.fraud.engine.domain.model.FraudOutcome;
import com.druzod.fraud.engine.domain.model.RuleOutcomePerformance;
import com.druzod.fraud.engine.domain.model.TransactionId;
import com.druzod.fraud.engine.domain.port.OutcomeRepositoryPort;
import com.druzod.fraud.engine.domain.rule.RuleId;
import com.github.f4b6a3.uuid.UuidCreator;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Append-only outcome store. Version is assigned here (next per-evaluation sequence) inside the caller's transaction. */
@Repository
public class OutcomePersistenceAdapter implements OutcomeRepositoryPort {

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    @Transactional
    public EvaluationOutcome append(EvaluationOutcome outcome) {
        var versionRow = entityManager.createNativeQuery(
                        "SELECT COALESCE(MAX(version), 0) FROM fraud_outcomes WHERE evaluation_id = ?")
                .setParameter(1, outcome.evaluationId())
                .getSingleResult();
        int nextVersion = ((Number) versionRow).intValue() + 1;
        var stored = new EvaluationOutcome(UuidCreator.getTimeOrderedEpoch(), outcome.evaluationId(),
                outcome.transactionId(), outcome.outcome(), outcome.dispositionReason(),
                outcome.recordedBy(), outcome.recordedAt(), outcome.source(), nextVersion);
        entityManager.createNativeQuery("""
                        INSERT INTO fraud_outcomes
                            (id, evaluation_id, transaction_id, outcome, disposition_reason, recorded_by, recorded_at, source, version)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """)
                .setParameter(1, stored.id())
                .setParameter(2, stored.evaluationId())
                .setParameter(3, stored.transactionId().value())
                .setParameter(4, stored.outcome().name())
                .setParameter(5, stored.dispositionReason())
                .setParameter(6, stored.recordedBy())
                .setParameter(7, Timestamp.from(stored.recordedAt()))
                .setParameter(8, stored.source())
                .setParameter(9, stored.version())
                .executeUpdate();
        return stored;
    }

    @Override
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public Optional<EvaluationOutcome> latestByEvaluationId(UUID evaluationId) {
        java.util.List<Object[]> rows = entityManager.createNativeQuery(selectSql() + " ORDER BY version DESC LIMIT 1")
                .setParameter(1, evaluationId)
                .getResultList();
        return rows.isEmpty() ? Optional.empty() : Optional.of(toOutcome((Object[]) rows.get(0)));
    }

    @Override
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public List<EvaluationOutcome> historyByEvaluationId(UUID evaluationId) {
        java.util.List<Object[]> rows = entityManager.createNativeQuery(selectSql() + " ORDER BY version ASC")
                .setParameter(1, evaluationId)
                .getResultList();
        var out = new ArrayList<EvaluationOutcome>();
        for (Object[] row : rows) out.add(toOutcome(row));
        return out;
    }

    @Override
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public List<RuleOutcomePerformance> rulePerformance(Instant from, Instant to) {
        java.util.List<Object[]> rows = entityManager.createNativeQuery("""
                        SELECT f.rule_id,
                               COUNT(*) AS fired,
                               COUNT(*) FILTER (WHERE o.outcome = 'CONFIRMED_FRAUD') AS confirmed,
                               COUNT(*) FILTER (WHERE o.outcome = 'LEGITIMATE') AS legitimate,
                               COUNT(*) FILTER (WHERE o.outcome = 'INCONCLUSIVE') AS inconclusive
                        FROM fraud_flag f
                        JOIN evaluation e ON e.id = f.evaluation_id
                        LEFT JOIN LATERAL (
                            SELECT fo.outcome FROM fraud_outcomes fo
                            WHERE fo.evaluation_id = e.id
                            ORDER BY fo.version DESC LIMIT 1
                        ) o ON true
                        WHERE e.evaluated_at >= :from AND e.evaluated_at <= :to
                        GROUP BY f.rule_id
                        ORDER BY f.rule_id
                        """)
                .setParameter("from", Timestamp.from(from))
                .setParameter("to", Timestamp.from(to))
                .getResultList();
        var out = new ArrayList<RuleOutcomePerformance>();
        for (Object[] row : rows) {
            long confirmed = toLong(row[2]);
            long legitimate = toLong(row[3]);
            Double precision = (confirmed + legitimate) == 0 ? null
                    : (double) confirmed / (double) (confirmed + legitimate);
            out.add(new RuleOutcomePerformance(new RuleId((String) row[0]),
                    toLong(row[1]), confirmed, legitimate, toLong(row[4]), precision));
        }
        return out;
    }

    @Override
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public java.util.List<com.druzod.fraud.engine.domain.model.LabeledEvaluationRef> findLabeledEvaluations(Instant from, Instant to, int limit) {
        java.util.List<Object[]> rows = entityManager.createNativeQuery("""
                        SELECT fo.evaluation_id, fo.transaction_id, fo.outcome
                        FROM fraud_outcomes fo
                        JOIN evaluation e ON e.id = fo.evaluation_id
                        WHERE e.evaluated_at >= :from AND e.evaluated_at <= :to
                          AND fo.outcome IN ('CONFIRMED_FRAUD', 'LEGITIMATE')
                          AND NOT EXISTS (
                              SELECT 1 FROM fraud_outcomes newer
                              WHERE newer.evaluation_id = fo.evaluation_id
                                AND newer.version > fo.version
                          )
                        ORDER BY e.evaluated_at ASC
                        """)
                .setParameter("from", Timestamp.from(from))
                .setParameter("to", Timestamp.from(to))
                .setMaxResults(Math.max(1, limit))
                .getResultList();
        var out = new java.util.ArrayList<com.druzod.fraud.engine.domain.model.LabeledEvaluationRef>();
        for (Object[] row : rows) {
            out.add(new com.druzod.fraud.engine.domain.model.LabeledEvaluationRef(
                    (java.util.UUID) row[0], new TransactionId((java.util.UUID) row[1]),
                    FraudOutcome.valueOf((String) row[2])));
        }
        return out;
    }

    private static String selectSql() {
        return """
                SELECT id, evaluation_id, transaction_id, outcome, disposition_reason,
                       recorded_by, recorded_at, source, version
                FROM fraud_outcomes WHERE evaluation_id = ?
                """;
    }

    private static EvaluationOutcome toOutcome(Object[] row) {
        return new EvaluationOutcome(
                (UUID) row[0],
                (UUID) row[1],
                new TransactionId((UUID) row[2]),
                FraudOutcome.valueOf((String) row[3]),
                (String) row[4],
                (String) row[5],
                toInstant(row[6]),
                (String) row[7],
                ((Number) row[8]).intValue());
    }

    private static Instant toInstant(Object value) {
        if (value instanceof Instant instant) return instant;
        if (value instanceof OffsetDateTime odt) return odt.toInstant();
        if (value instanceof Timestamp ts) return ts.toInstant();
        if (value instanceof java.util.Date date) return date.toInstant();
        throw new IllegalStateException("Unexpected timestamptz type: " + value);
    }

    private static long toLong(Object value) {
        return value instanceof Number n ? n.longValue() : 0L;
    }
}
