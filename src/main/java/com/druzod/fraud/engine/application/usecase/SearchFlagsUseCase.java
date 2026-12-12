package com.druzod.fraud.engine.application.usecase;

import com.druzod.fraud.engine.domain.port.FlagPage;
import com.druzod.fraud.engine.domain.port.FlagQuery;

public interface SearchFlagsUseCase {
    FlagPage handle(FlagQuery query);

    /** One flag by primary key (amended per docs/contract-change-requests.md). */
    java.util.Optional<com.druzod.fraud.engine.domain.port.FlagView> findById(java.util.UUID flagId);
}
