package com.druzod.fraud.engine.application.usecase;

import com.druzod.fraud.engine.application.dto.FeatureExportItem;
import com.druzod.fraud.engine.application.engine.FeatureExtractor;
import com.druzod.fraud.engine.application.engine.HistoryLoader;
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
 * Recomputes features for labeled historical evaluations (outcome-first: only evaluations
 * with a CONFIRMED_FRAUD/LEGITIMATE latest outcome are loaded, so export cost scales with
 * labeled volume, not total traffic). History is loaded as of each transaction's
 * occurredAt (never future data) — replayable and leak-free for chronological splits.
 * Limitation: transactions already pruned by retention cannot be exported (skipped).
 */
public final class ExportFeaturesUseCaseImpl implements ExportFeaturesUseCase {

    private static final Set<Signal> ALL_SIGNALS = Set.of(
            Signal.RECENT_TRANSACTIONS, Signal.MERCHANT_HISTORY, Signal.BASELINE_STATS, Signal.LAST_LOCATION);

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
        var labeled = outcomes.findLabeledEvaluations(from, to, capped);
        var out = new ArrayList<FeatureExportItem>(labeled.size());
        for (var ref : labeled) {
            var transaction = transactions.findById(ref.transactionId()).orElse(null);
            var evaluation = evaluations.findById(new com.druzod.fraud.engine.domain.model.EvaluationId(ref.evaluationId())).orElse(null);
            if (transaction == null || evaluation == null) {
                continue;
            }
            var history = historyLoader.load(transaction.customerId(), transaction.occurredAt(),
                    ALL_SIGNALS, transaction.id(), transaction.amount().currency());
            var features = featureExtractor.extract(transaction, history,
                    evaluation.totalScore(), evaluation.flags().size());
            out.add(new FeatureExportItem(evaluation.id().value(), ref.transactionId().value(),
                    evaluation.decision(), evaluation.totalScore(), ref.outcome(), features));
        }
        return out;
    }
}
