package com.druzod.fraud.engine.application.usecase;

import com.druzod.fraud.engine.application.dto.FeatureExportItem;

import java.time.Instant;
import java.util.List;

public interface ExportFeaturesUseCase {
    /**
     * Historical, event-time-correct feature export for the offline training pipeline:
     * evaluations in [from, to] that carry a CONFIRMED_FRAUD or LEGITIMATE outcome
     * (INCONCLUSIVE excluded), each with features recomputed from as-of-event-time history.
     */
    List<FeatureExportItem> handle(Instant from, Instant to, int limit);
}
