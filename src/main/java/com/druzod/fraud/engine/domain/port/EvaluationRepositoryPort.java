package com.druzod.fraud.engine.domain.port;

import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.Evaluation;
import com.druzod.fraud.engine.domain.model.TransactionId;
import com.druzod.fraud.engine.domain.rule.RuleId;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

/** Persistence port for evaluations/flags. Implementations live in adapter.out.persistence. */
public interface EvaluationRepositoryPort {
    /** Persist evaluation + flags + errors in one transaction. Idempotent per (transactionId, rulesetVersion): a duplicate insert is a no-op, not an error (supports replay §7). */
    void save(Evaluation evaluation);

    /** Latest evaluation for a transaction (by evaluated_at). */
    Optional<Evaluation> findByTransactionId(TransactionId id);

    /** Keyset-paginated flag search; see {@link FlagQuery}. */
    FlagPage search(FlagQuery query);

    /** One flag by primary key (amended post-Phase-1 per docs/contract-change-requests.md). */
    Optional<FlagView> findFlagById(java.util.UUID flagId);

    /** One evaluation by its own id (outbox relay; amended post-Phase-1). */
    Optional<Evaluation> findById(com.druzod.fraud.engine.domain.model.EvaluationId evaluationId);

    CustomerRiskSummary summarise(CustomerId customerId, Duration window);

    Map<RuleId, RuleHitStats> hitStats(Duration window);
}
