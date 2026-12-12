package com.druzod.fraud.engine.application.usecase;

import com.druzod.fraud.engine.domain.model.RuleOutcomePerformance;

import java.time.Instant;
import java.util.List;

public interface RulePerformanceUseCase {
    List<RuleOutcomePerformance> handle(Instant from, Instant to);
}
