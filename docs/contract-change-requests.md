# Contract change requests

## Lane D (REST) — 2026-12-12: find flag by id

**Request:** add a find-by-flag-id operation to the frozen contracts, e.g.
`SearchFlagsUseCase.findByFlagId(UUID)` returning `Optional<FlagView>`, or an
equivalent `EvaluationRepositoryPort.findFlagById(UUID)`.

**Why:** §8 requires `GET /api/v1/flags/{flagId}`, but the frozen
`SearchFlagsUseCase` only exposes a paginated `search(FlagQuery)`. Lane D therefore
implements the endpoint by searching with `includeShadow=true, limit=200` and
filtering in memory. A flag outside the first 200 search results incorrectly
returns 404. This is a correctness limitation, documented in
`FlagController` Javadoc. Lane D does not edit the frozen contract; orchestrator
to amend between phases if accepted.
