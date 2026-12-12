package com.druzod.fraud.engine.application.usecase;

import com.druzod.fraud.engine.application.dto.AiConfigUpdateCommand;
import com.druzod.fraud.engine.domain.model.AiConfigSnapshot;

public interface ManageAiConfigUseCase {
    AiConfigSnapshot get();

    /** Applies the partial update onto the current snapshot, persists it as the next version, and swaps it in atomically. */
    AiConfigSnapshot update(AiConfigUpdateCommand command);
}
