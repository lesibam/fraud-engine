package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.model.Evaluation;
import com.druzod.fraud.engine.domain.model.Transaction;

/**
 * Orchestrates one evaluation (§7 steps 1–7). Pure orchestration: no persistence.
 * Implementations must isolate rule failures (D3) and use event time only (D5).
 */
public interface RuleEngine {
    Evaluation evaluate(Transaction transaction);
}
