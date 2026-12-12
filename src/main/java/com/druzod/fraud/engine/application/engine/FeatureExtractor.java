package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.model.FraudFeatureVector;
import com.druzod.fraud.engine.domain.model.Transaction;
import com.druzod.fraud.engine.domain.rule.CustomerHistory;

/**
 * Builds the versioned feature vector for ML scoring from the transaction and its
 * as-of-event-time history snapshot. Pure: same inputs -> same vector (replayable).
 * Precondition: history was actually loaded for this evaluation (the engine ensures
 * the ML signals are in the union whenever ML mode is not OFF).
 */
public interface FeatureExtractor {
    FraudFeatureVector extract(Transaction transaction, CustomerHistory history, int ruleScore, int ruleCount);
}
