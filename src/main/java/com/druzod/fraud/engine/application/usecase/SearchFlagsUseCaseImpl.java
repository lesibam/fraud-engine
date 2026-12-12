package com.druzod.fraud.engine.application.usecase;

import com.druzod.fraud.engine.domain.port.EvaluationRepositoryPort;
import com.druzod.fraud.engine.domain.port.FlagPage;
import com.druzod.fraud.engine.domain.port.FlagQuery;

public final class SearchFlagsUseCaseImpl implements SearchFlagsUseCase {
    private final EvaluationRepositoryPort evaluations;

    public SearchFlagsUseCaseImpl(EvaluationRepositoryPort evaluations) {
        this.evaluations = evaluations;
    }

    @Override
    public FlagPage handle(FlagQuery query) {
        return evaluations.search(query);
    }

    @Override
    public java.util.Optional<com.druzod.fraud.engine.domain.port.FlagView> findById(java.util.UUID flagId) {
        return evaluations.findFlagById(flagId);
    }
}
