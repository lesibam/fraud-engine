package com.druzod.fraud.engine.adapter.out.persistence.adapter;

import com.druzod.fraud.engine.adapter.out.persistence.entity.FraudFlagEntity;
import com.druzod.fraud.engine.adapter.out.persistence.entity.RuleErrorEntity;
import com.druzod.fraud.engine.adapter.out.persistence.mapper.PersistenceMapper;
import com.druzod.fraud.engine.adapter.out.persistence.repository.EvaluationJpaRepository;
import com.druzod.fraud.engine.adapter.out.persistence.repository.FraudFlagJpaRepository;
import com.druzod.fraud.engine.adapter.out.persistence.repository.RuleDefinitionJpaRepository;
import com.druzod.fraud.engine.adapter.out.persistence.repository.RuleErrorJpaRepository;
import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.Decision;
import com.druzod.fraud.engine.domain.model.Evaluation;
import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.model.TransactionId;
import com.druzod.fraud.engine.domain.port.CustomerRiskSummary;
import com.druzod.fraud.engine.domain.port.EvaluationRepositoryPort;
import com.druzod.fraud.engine.domain.port.FlagPage;
import com.druzod.fraud.engine.domain.port.FlagQuery;
import com.druzod.fraud.engine.domain.port.FlagView;
import com.druzod.fraud.engine.domain.port.RuleHitStats;
import com.druzod.fraud.engine.domain.rule.RuleId;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

/**
 * {@link EvaluationRepositoryPort} backed by Postgres.
 *
 * <p><b>Keyset cursor format (opaque to callers):</b> base64url (no padding) of the UTF-8 string
 * {@code "<createdAtEpochMilli>|<flagId>"} for the last flag of the previous page, interpreted as
 * {@code (fraud_flag.created_at, fraud_flag.id) < (cursorInstant, cursorId)} matching
 * {@code ORDER BY created_at DESC, id DESC} and {@code idx_flag_created_id}. Because the cursor
 * carries epoch <i>milli</i>seconds, {@code created_at} values written by this adapter are truncated
 * to milliseconds so that truncation is lossless. A malformed cursor is rejected with
 * {@link IllegalArgumentException}.</p>
 *
 * <p><b>{@code hitStats} definition:</b> whether a rule was evaluated at all is not persisted when it
 * did not fire, so post-hoc <i>evaluated</i> is defined as the number of evaluations in the window
 * (every seeded rule is assumed to have been evaluated for each). <i>fired</i> counts all
 * {@code fraud_flag} rows for the rule in the window (shadow included), <i>errored</i> counts
 * {@code rule_error} rows, and {@code fireRate = fired / evaluated} (0 when evaluated is 0).
 * Every seeded rule appears in the result, plus any rule observed in flags/errors.</p>
 *
 * <p><b>{@code summarise} definition:</b> aggregates over evaluations (by {@code evaluated_at}) for
 * the customer in {@code [now-window, now]}. {@code transactionCount} is the evaluation count,
 * {@code flaggedCount} the number of those evaluations having at least one flag.</p>
 */
@Repository
public class EvaluationPersistenceAdapter implements EvaluationRepositoryPort {

    private static final ObjectMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() { };

    private final EvaluationJpaRepository evaluationRepository;
    private final FraudFlagJpaRepository flagRepository;
    private final RuleErrorJpaRepository errorRepository;
    private final RuleDefinitionJpaRepository ruleDefinitionRepository;
    private final java.time.Duration suppressionCooldown;

    @PersistenceContext
    private EntityManager entityManager;

    public EvaluationPersistenceAdapter(EvaluationJpaRepository evaluationRepository,
                                        FraudFlagJpaRepository flagRepository,
                                        RuleErrorJpaRepository errorRepository,
                                        RuleDefinitionJpaRepository ruleDefinitionRepository,
                                        @org.springframework.beans.factory.annotation.Value("${fraud.engine.suppression.cooldown:PT60M}")
                                        java.time.Duration suppressionCooldown) {
        this.evaluationRepository = evaluationRepository;
        this.flagRepository = flagRepository;
        this.errorRepository = errorRepository;
        this.ruleDefinitionRepository = ruleDefinitionRepository;
        this.suppressionCooldown = suppressionCooldown == null ? java.time.Duration.ofMinutes(60) : suppressionCooldown;
    }

    /**
     * AUD-06: true when the same (customer, rule) already flagged within the cooldown
     * window — the repeat flag row is suppressed (evaluation + outbox still persist;
     * the relay reloads flags from DB, so suppressed flags never reach consumers).
     */
    private boolean isSuppressed(String customerId, String ruleId, Instant now) {
        if (suppressionCooldown.isZero() || suppressionCooldown.isNegative()) {
            return false;
        }
        Object recent = entityManager.createNativeQuery("""
                        SELECT EXISTS(
                            SELECT 1 FROM fraud_flag
                            WHERE customer_id = ? AND rule_id = ? AND created_at >= ?
                        )
                        """)
                .setParameter(1, customerId)
                .setParameter(2, ruleId)
                .setParameter(3, Timestamp.from(now.minus(suppressionCooldown)))
                .getSingleResult();
        return Boolean.TRUE.equals(recent);
    }

    /**
     * Persists evaluation + flags + rule errors in one transaction. Idempotent on
     * {@code (transaction_id, ruleset_version)}: the evaluation row is inserted with
     * {@code ON CONFLICT DO NOTHING}; on conflict nothing else is written (duplicate is a no-op).
     */
    @Override
    @Transactional
    public void save(Evaluation evaluation) {
        int inserted = entityManager.createNativeQuery("""
                        INSERT INTO evaluation
                            (id, transaction_id, customer_id, ruleset_version, decision, total_score, duration_millis, evaluated_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                        ON CONFLICT (transaction_id, ruleset_version) DO NOTHING
                        """)
                .setParameter(1, evaluation.id().value())
                .setParameter(2, evaluation.transactionId().value())
                .setParameter(3, evaluation.customerId().value())
                .setParameter(4, evaluation.rulesetVersion().value())
                .setParameter(5, evaluation.decision().name())
                .setParameter(6, evaluation.totalScore())
                .setParameter(7, (int) evaluation.durationMillis())
                .setParameter(8, Timestamp.from(evaluation.evaluatedAt()))
                .executeUpdate();
        if (inserted != 1) {
            return;
        }
        var now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        for (var flag : evaluation.flags()) {
            if (isSuppressed(evaluation.customerId().value(), flag.ruleId().value(), now)) {
                continue; // AUD-06 cooldown: evaluation/outbox still recorded, no repeat alert row
            }
            flagRepository.save(new FraudFlagEntity(com.github.f4b6a3.uuid.UuidCreator.getTimeOrderedEpoch(), evaluation.id().value(),
                    evaluation.transactionId().value(), evaluation.customerId().value(), flag.ruleId().value(),
                    flag.ruleVersion(), flag.severity(), flag.score(), flag.reason(),
                    PersistenceMapper.copy(flag.evidence()), flag.shadow(), now));
        }
        for (var error : evaluation.errors()) {
            errorRepository.save(new RuleErrorEntity(com.github.f4b6a3.uuid.UuidCreator.getTimeOrderedEpoch(), evaluation.id().value(),
                    error.ruleId().value(), error.ruleVersion(), error.message(), now));
        }
        if (evaluation.isFlagged()) {
            // Transactional outbox (ADR 0004 amended): same-tx row relayed to Kafka by OutboxRelay.
            // Correlation captured here (ingress thread) so the async relay can propagate it.
            entityManager.createNativeQuery("""
                            INSERT INTO flag_outbox (evaluation_id, created_at, correlation_id, traceparent)
                            VALUES (?, ?, ?, ?)
                            ON CONFLICT (evaluation_id) DO NOTHING
                            """)
                    .setParameter(1, evaluation.id().value())
                    .setParameter(2, Timestamp.from(now))
                    .setParameter(3, com.druzod.fraud.engine.application.engine.CorrelationContext.correlationId())
                    .setParameter(4, com.druzod.fraud.engine.application.engine.CorrelationContext.traceparent().orElse(null))
                    .executeUpdate();
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Evaluation> findById(com.druzod.fraud.engine.domain.model.EvaluationId evaluationId) {
        return evaluationRepository.findById(evaluationId.value())
                .map(e -> PersistenceMapper.toDomain(e,
                        flagRepository.findByEvaluationIdOrderByCreatedAtAscIdAsc(e.getId()),
                        errorRepository.findByEvaluationIdOrderByCreatedAtAscIdAsc(e.getId())));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Evaluation> findByTransactionId(TransactionId id) {
        return evaluationRepository.findTopByTransactionIdOrderByEvaluatedAtDesc(id.value())
                .map(e -> PersistenceMapper.toDomain(e,
                        flagRepository.findByEvaluationIdOrderByCreatedAtAscIdAsc(e.getId()),
                        errorRepository.findByEvaluationIdOrderByCreatedAtAscIdAsc(e.getId())));
    }

    /**
     * Keyset search over {@code fraud_flag} joined to {@code evaluation} (decision) and
     * {@code transaction} (occurredAt). {@code from}/{@code to} apply to {@code fraud_flag.created_at}
     * as a half-open range {@code [from, to)}. Fetches {@code limit+1} rows to compute {@code hasMore}
     * and the next cursor.
     */
    @Override
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public FlagPage search(FlagQuery query) {
        var conditions = new ArrayList<String>();
        if (!query.includeShadow()) {
            conditions.add("f.shadow = false");
        }
        if (query.customerId().isPresent()) {
            conditions.add("f.customer_id = :customerId");
        }
        if (query.ruleId().isPresent()) {
            conditions.add("f.rule_id = :ruleId");
        }
        if (query.minSeverity().isPresent()) {
            conditions.add("f.severity IN :severities");
        }
        if (query.decision().isPresent()) {
            conditions.add("e.decision = :decision");
        }
        if (query.from().isPresent()) {
            conditions.add("f.created_at >= :from");
        }
        if (query.to().isPresent()) {
            conditions.add("f.created_at < :to");
        }
        Cursor cursor = query.cursor().map(EvaluationPersistenceAdapter::decodeCursor).orElse(null);
        if (cursor != null) {
            conditions.add("(f.created_at, f.id) < (:cursorAt, :cursorId)");
        }

        String sql = """
                SELECT f.id, f.transaction_id, f.customer_id, f.rule_id, f.rule_version,
                       f.severity, f.score, f.reason, CAST(f.evidence AS text), f.shadow,
                       e.decision, t.occurred_at, f.created_at
                FROM fraud_flag f
                JOIN evaluation e ON e.id = f.evaluation_id
                JOIN "transaction" t ON t.id = f.transaction_id
                """;
        if (!conditions.isEmpty()) {
            sql += " WHERE " + String.join(" AND ", conditions);
        }
        sql += " ORDER BY f.created_at DESC, f.id DESC";

        Query nativeQuery = entityManager.createNativeQuery(sql).setMaxResults(query.limit() + 1);
        if (query.customerId().isPresent()) {
            nativeQuery.setParameter("customerId", query.customerId().get().value());
        }
        if (query.ruleId().isPresent()) {
            nativeQuery.setParameter("ruleId", query.ruleId().get().value());
        }
        if (query.minSeverity().isPresent()) {
            var severities = new ArrayList<String>();
            for (var severity : Severity.values()) {
                if (severity.ordinal() >= query.minSeverity().get().ordinal()) {
                    severities.add(severity.name());
                }
            }
            nativeQuery.setParameter("severities", severities);
        }
        if (query.decision().isPresent()) {
            nativeQuery.setParameter("decision", query.decision().get().name());
        }
        query.from().ifPresent(from -> nativeQuery.setParameter("from", Timestamp.from(from)));
        query.to().ifPresent(to -> nativeQuery.setParameter("to", Timestamp.from(to)));
        if (cursor != null) {
            nativeQuery.setParameter("cursorAt", Timestamp.from(cursor.createdAt()));
            nativeQuery.setParameter("cursorId", cursor.id());
        }

        List<Object[]> rows = nativeQuery.getResultList();
        boolean hasMore = rows.size() > query.limit();
        var pageRows = hasMore ? rows.subList(0, query.limit()) : rows;
        var items = pageRows.stream().map(EvaluationPersistenceAdapter::toFlagView).toList();
        Optional<String> nextCursor = Optional.empty();
        if (hasMore && !items.isEmpty()) {
            var last = items.get(items.size() - 1);
            nextCursor = Optional.of(encodeCursor(last.createdAt(), last.flagId()));
        }
        return new FlagPage(items, nextCursor, hasMore);
    }

    @Override
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public Optional<FlagView> findFlagById(UUID flagId) {
        var rows = entityManager.createNativeQuery("""
                        SELECT f.id, f.transaction_id, f.customer_id, f.rule_id, f.rule_version,
                               f.severity, f.score, f.reason, CAST(f.evidence AS text), f.shadow,
                               e.decision, t.occurred_at, f.created_at
                        FROM fraud_flag f
                        JOIN evaluation e ON e.id = f.evaluation_id
                        JOIN "transaction" t ON t.id = f.transaction_id
                        WHERE f.id = :flagId
                        """)
                .setParameter("flagId", flagId)
                .getResultList();
        return rows.isEmpty() ? Optional.empty() : Optional.of(toFlagView((Object[]) rows.get(0)));
    }

    @Override
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public CustomerRiskSummary summarise(CustomerId customerId, Duration window) {
        var now = Instant.now();
        var from = now.minus(window);

        var agg = (Object[]) entityManager.createNativeQuery("""
                        SELECT COUNT(e.id),
                               COUNT(DISTINCT CASE WHEN EXISTS (SELECT 1 FROM fraud_flag f WHERE f.evaluation_id = e.id) THEN e.id END),
                               COALESCE(MAX(e.total_score), 0),
                               COALESCE(AVG(e.total_score), 0)
                        FROM evaluation e
                        WHERE e.customer_id = :customerId AND e.evaluated_at >= :from AND e.evaluated_at <= :to
                        """)
                .setParameter("customerId", customerId.value())
                .setParameter("from", Timestamp.from(from))
                .setParameter("to", Timestamp.from(now))
                .getSingleResult();
        long transactionCount = toLong(agg[0]);
        long flaggedCount = toLong(agg[1]);
        int maxScore = toInt(agg[2]);
        double averageScore = agg[3] == null ? 0.0 : ((Number) agg[3]).doubleValue();

        var decisionCounts = new LinkedHashMap<Decision, Long>();
        for (Object[] row : (List<Object[]>) entityManager.createNativeQuery("""
                        SELECT e.decision, COUNT(*) FROM evaluation e
                        WHERE e.customer_id = :customerId AND e.evaluated_at >= :from AND e.evaluated_at <= :to
                        GROUP BY e.decision
                        """)
                .setParameter("customerId", customerId.value())
                .setParameter("from", Timestamp.from(from))
                .setParameter("to", Timestamp.from(now))
                .getResultList()) {
            decisionCounts.put(Decision.valueOf((String) row[0]), toLong(row[1]));
        }

        var topRules = new LinkedHashMap<RuleId, Long>();
        for (Object[] row : (List<Object[]>) entityManager.createNativeQuery("""
                        SELECT f.rule_id, COUNT(*) FROM fraud_flag f
                        JOIN evaluation e ON e.id = f.evaluation_id
                        WHERE e.customer_id = :customerId AND e.evaluated_at >= :from AND e.evaluated_at <= :to
                        GROUP BY f.rule_id ORDER BY COUNT(*) DESC, f.rule_id ASC
                        """)
                .setParameter("customerId", customerId.value())
                .setParameter("from", Timestamp.from(from))
                .setParameter("to", Timestamp.from(now))
                .getResultList()) {
            topRules.put(new RuleId((String) row[0]), toLong(row[1]));
        }

        return new CustomerRiskSummary(customerId, transactionCount, flaggedCount,
                maxScore, averageScore, decisionCounts, topRules);
    }

    @Override
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public Map<RuleId, RuleHitStats> hitStats(Duration window) {
        var now = Instant.now();
        var from = now.minus(window);

        long evaluated = toLong(entityManager.createNativeQuery("""
                        SELECT COUNT(*) FROM evaluation e
                        WHERE e.evaluated_at >= :from AND e.evaluated_at <= :to
                        """)
                .setParameter("from", Timestamp.from(from))
                .setParameter("to", Timestamp.from(now))
                .getSingleResult());

        var firedByRule = new TreeMap<String, Long>();
        for (Object[] row : (List<Object[]>) entityManager.createNativeQuery("""
                        SELECT f.rule_id, COUNT(*) FROM fraud_flag f
                        JOIN evaluation e ON e.id = f.evaluation_id
                        WHERE e.evaluated_at >= :from AND e.evaluated_at <= :to
                        GROUP BY f.rule_id
                        """)
                .setParameter("from", Timestamp.from(from))
                .setParameter("to", Timestamp.from(now))
                .getResultList()) {
            firedByRule.put((String) row[0], toLong(row[1]));
        }

        var erroredByRule = new TreeMap<String, Long>();
        for (Object[] row : (List<Object[]>) entityManager.createNativeQuery("""
                        SELECT r.rule_id, COUNT(*) FROM rule_error r
                        JOIN evaluation e ON e.id = r.evaluation_id
                        WHERE e.evaluated_at >= :from AND e.evaluated_at <= :to
                        GROUP BY r.rule_id
                        """)
                .setParameter("from", Timestamp.from(from))
                .setParameter("to", Timestamp.from(now))
                .getResultList()) {
            erroredByRule.put((String) row[0], toLong(row[1]));
        }

        var ruleIds = new TreeMap<String, Boolean>();
        ruleDefinitionRepository.findAll().forEach(e -> ruleIds.put(e.getRuleId(), Boolean.TRUE));
        firedByRule.keySet().forEach(id -> ruleIds.put(id, Boolean.TRUE));
        erroredByRule.keySet().forEach(id -> ruleIds.put(id, Boolean.TRUE));

        var result = new LinkedHashMap<RuleId, RuleHitStats>();
        for (var ruleIdValue : ruleIds.keySet()) {
            long fired = firedByRule.getOrDefault(ruleIdValue, 0L);
            long errored = erroredByRule.getOrDefault(ruleIdValue, 0L);
            double fireRate = evaluated == 0 ? 0.0 : (double) fired / (double) evaluated;
            result.put(new RuleId(ruleIdValue), new RuleHitStats(new RuleId(ruleIdValue), evaluated, fired, errored, fireRate));
        }
        return result;
    }

    // --- cursor helpers ---

    private record Cursor(Instant createdAt, UUID id) {
    }

    static String encodeCursor(Instant createdAt, UUID flagId) {
        String raw = createdAt.toEpochMilli() + "|" + flagId;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    static Cursor decodeCursor(String cursor) {
        try {
            String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            String[] parts = raw.split("\\|", -1);
            if (parts.length != 2) {
                throw new IllegalArgumentException("Invalid cursor");
            }
            long epochMilli = Long.parseLong(parts[0]);
            return new Cursor(Instant.ofEpochMilli(epochMilli), UUID.fromString(parts[1]));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid cursor: " + cursor, e);
        }
    }

    // --- row conversion helpers ---

    private static FlagView toFlagView(Object[] row) {
        Map<String, Object> evidence = parseEvidence((String) row[8]);
        return new FlagView(
                (UUID) row[0],
                new TransactionId((UUID) row[1]),
                new CustomerId((String) row[2]),
                new RuleId((String) row[3]),
                toInt(row[4]),
                Severity.valueOf((String) row[5]),
                toInt(row[6]),
                (String) row[7],
                evidence,
                row[9] instanceof Boolean b && b,
                Decision.valueOf((String) row[10]),
                toInstant(row[11]),
                toInstant(row[12]));
    }

    private static Map<String, Object> parseEvidence(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            Map<String, Object> parsed = JSON.readValue(json, MAP_TYPE);
            return parsed == null ? Map.of() : parsed;
        } catch (RuntimeException e) {
            throw new IllegalStateException("Stored fraud_flag evidence is not valid JSON object", e);
        }
    }

    private static Instant toInstant(Object value) {
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof OffsetDateTime odt) {
            return odt.toInstant();
        }
        if (value instanceof Timestamp ts) {
            return ts.toInstant();
        }
        if (value instanceof java.util.Date date) {
            return date.toInstant();
        }
        throw new IllegalStateException("Unexpected timestamptz value type: "
                + (value == null ? "null" : value.getClass().getName()));
    }

    private static long toLong(Object value) {
        if (value instanceof Number n) {
            return n.longValue();
        }
        throw new IllegalStateException("Unexpected numeric value: " + value);
    }

    private static int toInt(Object value) {
        if (value instanceof Number n) {
            return n.intValue();
        }
        if (value instanceof BigDecimal bd) {
            return bd.intValue();
        }
        throw new IllegalStateException("Unexpected numeric value: " + value);
    }
}
