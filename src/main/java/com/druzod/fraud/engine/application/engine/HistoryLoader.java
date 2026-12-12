package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.rule.CustomerHistory;
import com.druzod.fraud.engine.domain.rule.Signal;

import java.time.Instant;
import java.util.Set;

/** Loads exactly the union of required signals, once per evaluation (D2). Empty snapshot if union is empty. */
public interface HistoryLoader {
    /**
     * @param subjectTransactionId excluded from snapshot (subject may already be persisted in Kafka path)
     * @param subjectCurrency currency used for Money-valued snapshot aggregates (sum/median)
     */
    CustomerHistory load(CustomerId customerId, Instant occurredAt, Set<Signal> signals,
                         com.druzod.fraud.engine.domain.model.TransactionId subjectTransactionId,
                         String subjectCurrency);
}
