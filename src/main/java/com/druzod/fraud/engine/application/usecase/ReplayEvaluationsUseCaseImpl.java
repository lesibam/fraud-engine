package com.druzod.fraud.engine.application.usecase;

import com.druzod.fraud.engine.application.dto.ReplayResult;
import com.druzod.fraud.engine.application.engine.RuleEngine;
import com.druzod.fraud.engine.domain.model.TransactionId;
import com.druzod.fraud.engine.domain.port.EvaluationRepositoryPort;
import com.druzod.fraud.engine.domain.port.TransactionRepositoryPort;

import java.time.Instant;
import java.util.Objects;

/**
 * Re-evaluates a historical window against the CURRENT ruleset. Same ruleset version ⇒
 * evaluation save is a no-op (unique transaction_id+ruleset_version); new ruleset ⇒ second row.
 */
public final class ReplayEvaluationsUseCaseImpl implements ReplayEvaluationsUseCase {

    private static final int PAGE_SIZE = 500;

    private final TransactionRepositoryPort transactions;
    private final EvaluationRepositoryPort evaluations;
    private final RuleEngine engine;

    public ReplayEvaluationsUseCaseImpl(TransactionRepositoryPort transactions,
                                        EvaluationRepositoryPort evaluations,
                                        RuleEngine engine) {
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.evaluations = Objects.requireNonNull(evaluations, "evaluations");
        this.engine = Objects.requireNonNull(engine, "engine");
    }

    @Override
    public ReplayResult handle(Instant from, Instant to, boolean dryRun, String actor) {
        long matched = 0;
        long evaluated = 0;
        long inserted = 0;
        TransactionId afterId = null;
        while (true) {
            var ids = transactions.findIdsOccurredBetween(from, to, PAGE_SIZE, afterId);
            if (ids.isEmpty()) {
                break;
            }
            for (TransactionId id : ids) {
                matched++;
                if (!dryRun) {
                    var transaction = transactions.findById(id);
                    if (transaction.isPresent()) {
                        var evaluation = engine.evaluate(transaction.get());
                        evaluated++;
                        boolean already = evaluations.findByTransactionId(id)
                                .map(existing -> existing.rulesetVersion().equals(evaluation.rulesetVersion()))
                                .orElse(false);
                        if (!already) {
                            evaluations.save(evaluation);
                            inserted++;
                        }
                    }
                }
            }
            afterId = ids.get(ids.size() - 1);
            if (ids.size() < PAGE_SIZE) {
                break;
            }
        }
        return new ReplayResult(matched, evaluated, inserted, dryRun);
    }
}
