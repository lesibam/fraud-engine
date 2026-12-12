package com.druzod.fraud.engine.application.usecase;

import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.port.CustomerRiskSummary;

import java.time.Duration;

public interface CustomerRiskSummaryUseCase {
    CustomerRiskSummary handle(CustomerId customerId, Duration window);
}
