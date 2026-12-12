package com.druzod.fraud.engine.application.usecase;

import com.druzod.fraud.engine.application.dto.FeatureExportItem;
import com.druzod.fraud.engine.application.engine.FeatureExtractor;
import com.druzod.fraud.engine.application.engine.HistoryLoader;
import com.druzod.fraud.engine.domain.model.FraudOutcome;
import com.druzod.fraud.engine.domain.model.TransactionId;
import com.druzod.fraud.engine.domain.port.EvaluationRepositoryPort;
import com.druzod.fraud.engine.domain.port.OutcomeRepositoryPort;
import com.druzod.fraud.engine.domain.port.TransactionRepositoryPort;
import com.druzod.fraud.engine.domain.rule.Signal;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Recomputes features for historical labeled evaluations. History is loaded as of each
 * transaction's occurredAt (never future data), so the export is replayable and leak-free
 * for chronological train/validation splits. Limitation: uses the latest evaluation per
 * transaction, and transactions already pruned by retention cannot be exported.
 */
public final class ExportFeaturesUseCaseImpl implements ExportFeaturesUseCase {

    private static final Set<Signal> ALL_SIGNALS = Set.of(
            Signal.RECENT_TRANSACTIONS, Signal.MERCHANT_HISTORY, Signal.BASELINE_STATS, Signal.LAST_LOCATION);
    private static final int PAGE_SIZE = 500;

    private final TransactionRepositoryPort transactions;
    private final EvaluationRepositoryPort evaluations;
    private final OutcomeRepositoryPort outcomes;
    private final HistoryLoader historyLoader;
    private final FeatureExtractor featureExtractor;

    public ExportFeaturesUseCaseImpl(TransactionRepositoryPort transactions,
                                     EvaluationRepositoryPort evaluations,
                                     OutcomeRepositoryPort outcomes,
                                     HistoryLoader historyLoader,
                                     FeatureExtractor featureExtractor) {
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.evaluations = Objects.requireNonNull(evaluations, "evaluations");
        this.outcomes = Objects.requireNonNull(outcomes, "outcomes");
        this.historyLoader = Objects.requireNonNull(historyLoader, "historyLoader");
        this.featureExtractor = Objects.requireNonNull(featureExtractor, "featureExtractor");
    }

    @Override
    public List<FeatureExportItem> handle(Instant from, Instant to, int limit) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("from must be before or equal to to");
        }
        int capped = Math.max(1, Math.min(limit, 10_000));
        var out = new ArrayList<FeatureExportItem>();
        TransactionId afterId = null;
        while (out.size() < capped) {
            var ids = transactions.findIdsOccurredBetween(from, to, PAGE_SIZE, afterId);
            if (ids.isEmpty()) break;
            for (TransactionId id : ids) {
                if (out.size() >= capped) break;
                var evaluation = evaluations.findByTransactionId(id).orElse(null);
                if (evaluation == null) continue;
                var outcome = outcomes.latestByEvaluationId(evaluation.id().value()).orElse(null);
                if (outcome == null || outcome.outcome() == FraudOutcome.INCONCLUSIVE) continue;
                var transaction = transactions.findById(id).orElse(null);
                if (transaction == null) continue;
                var history = historyLoader.load(transaction.customerId(), transaction.occurredAt(),
                        ALL_SIGNALS, transaction.id(), transaction.amount().currency());
                var features = featureExtractor.extract(transaction, history,
                        evaluation.totalScore(), evaluation.flags().size());
                out.add(new FeatureExportItem(evaluation.id().value(), id.value(),
                        evaluation.decision(), evaluation.totalScore(), outcome.outcome(), features));
            }
            afterId = ids.get(ids.size() - 1);
            if (ids.size() < PAGE_SIZE) break;
        }
        return out;
    }
}
