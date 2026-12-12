package com.druzod.fraud.engine.application.usecase;

import com.druzod.fraud.engine.application.dto.EvaluateTransactionCommand;
import com.druzod.fraud.engine.application.dto.EvaluationResult;

/**
 * claim → saveIfAbsent → evaluate → save in ONE database transaction; publish AFTER_COMMIT only.
 * Returns ALREADY_PROCESSED without re-evaluating when the claim fails (D4).
 */
public interface EvaluateTransactionUseCase {
    EvaluationResult handle(EvaluateTransactionCommand cmd);
}
