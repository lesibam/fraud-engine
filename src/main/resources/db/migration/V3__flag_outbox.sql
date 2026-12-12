-- Transactional outbox for flag notifications (ADR 0004, amended).
-- Written in the same DB transaction as the evaluation/flags; relayed to Kafka by OutboxRelay.
CREATE TABLE flag_outbox (
    evaluation_id uuid PRIMARY KEY,
    created_at    timestamptz NOT NULL DEFAULT now(),
    published_at  timestamptz
);

CREATE INDEX idx_flag_outbox_unpublished ON flag_outbox (created_at) WHERE published_at IS NULL;
