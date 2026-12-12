package com.druzod.fraud.engine.domain.port;

import com.druzod.fraud.engine.domain.model.Evaluation;
import com.druzod.fraud.engine.domain.model.FraudCaseSummary;

import java.util.Optional;

/**
 * Offline analyst copilot port (Stage 6, Spring AI adapter lives in adapter.out.ai).
 * Implementations must never influence fraud decisions, must treat evaluation content
 * as untrusted data (not instructions), and return empty when the assistant is disabled.
 */
public interface AnalystAssistantPort {
    Optional<FraudCaseSummary> summarize(Evaluation evaluation);
}
