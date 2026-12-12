# ADR 0004 — Flag publishing via transactional outbox (amended)

## Context
Publishing a flag event inside the DB transaction risks emitting a notification for an
evaluation that then rolls back. Publishing after commit (the original decision) risks losing
the notification entirely on a crash between commit and publish.

## Decision (amended: outbox implemented)
`EvaluateTransactionUseCase` runs claim→save→evaluate→save in one transaction (applied by the
config-layer `TransactionalEvaluateUseCase` decorator over a TransactionTemplate). When the
evaluation is flagged, `EvaluationPersistenceAdapter.save` inserts a `flag_outbox` row in that
same transaction (V3 migration). A scheduled `OutboxRelay` (1s poll) publishes each unpublished
row via `FlagPublisherPort` to `fraud.flags.raised.v1`, then marks it published.

## Consequences
No lost notifications: the outbox row commits or rolls back with the evaluation. Residual risk
is at-least-once duplicates — a crash between Kafka publish and marking `published_at` causes a
re-publish; consumers should dedupe on `evaluationId`. Multiple app instances relaying concurrently
can also duplicate rarely; acceptable for this scope, noted honestly. Published rows are retained
(unpublished-index is partial); pruning published rows is future retention work (ADR 0003).
