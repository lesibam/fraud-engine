package com.druzod.fraud.engine.adapter.out.persistence.adapter;

import com.druzod.fraud.engine.adapter.out.persistence.repository.RuleDefinitionJpaRepository;
import com.druzod.fraud.engine.domain.port.RuleHitStats;
import com.druzod.fraud.engine.domain.rule.RuleId;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Computes per-rule hit statistics over a trailing window (extracted from
 * EvaluationPersistenceAdapter, AUD-05; caching is AUD-04 in this class).
 *
 * <p><b>Definition:</b> whether a rule was evaluated at all is not persisted when it did not
 * fire, so post-hoc <i>evaluated</i> is the number of evaluations in the window (every seeded
 * rule is assumed evaluated for each). <i>fired</i> counts all {@code fraud_flag} rows in the
 * window (shadow included), <i>errored</i> counts {@code rule_error} rows, and
 * {@code fireRate = fired / evaluated} (0 when evaluated is 0). Every seeded rule appears,
 * plus any rule observed in flags/errors.</p>
 */
@Component
public class EvaluationHitStatsCalculator {

    /**
     * AUD-04: hit-stats aggregates scan the trailing window on every call (~1.5 s at
     * 400k rows measured). Results are cached per window for {@link #TTL} seconds —
     * the UI rules panel tolerates ≤45 s staleness in fired/errored counts; the
     * seeded-rule set itself comes from the same cached snapshot.
     */
    static final Duration TTL = Duration.ofSeconds(45);

    private record CacheEntry(Instant expiresAt, Map<RuleId, RuleHitStats> value) {
    }

    private final RuleDefinitionJpaRepository ruleDefinitionRepository;
    private final java.util.concurrent.ConcurrentHashMap<Duration, CacheEntry> cache =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final Object cacheLock = new Object();

    @PersistenceContext
    private EntityManager entityManager;

    public EvaluationHitStatsCalculator(RuleDefinitionJpaRepository ruleDefinitionRepository) {
        this.ruleDefinitionRepository = ruleDefinitionRepository;
    }

    @Transactional(readOnly = true)
    Map<RuleId, RuleHitStats> hitStats(Duration window) {
        var now = Instant.now();
        var cached = cache.get(window);
        if (cached != null && now.isBefore(cached.expiresAt())) {
            return cached.value();
        }
        synchronized (cacheLock) {
            cached = cache.get(window);
            now = Instant.now();
            if (cached != null && now.isBefore(cached.expiresAt())) {
                return cached.value();
            }
            var computed = java.util.Collections.unmodifiableMap(computeHitStats(window));
            cache.put(window, new CacheEntry(now.plus(TTL), computed));
            return computed;
        }
    }

    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    private Map<RuleId, RuleHitStats> computeHitStats(Duration window) {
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

    private static long toLong(Object value) {
        if (value instanceof Number n) {
            return n.longValue();
        }
        throw new IllegalStateException("Unexpected numeric value: " + value);
    }
}
