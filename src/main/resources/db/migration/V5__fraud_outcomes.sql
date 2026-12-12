-- Stage 1: outcome capture (append-only disposition history per evaluation).
CREATE TABLE fraud_outcomes (
    id                uuid PRIMARY KEY,
    evaluation_id     uuid NOT NULL REFERENCES evaluation (id) ON DELETE CASCADE,
    transaction_id    uuid NOT NULL,
    outcome           varchar(30) NOT NULL CHECK (outcome IN ('CONFIRMED_FRAUD', 'LEGITIMATE', 'INCONCLUSIVE')),
    disposition_reason text,
    recorded_by       varchar(150) NOT NULL,
    recorded_at       timestamptz NOT NULL DEFAULT now(),
    source            varchar(30) NOT NULL DEFAULT 'MANUAL',
    version           integer NOT NULL DEFAULT 1
);

CREATE INDEX idx_outcome_evaluation ON fraud_outcomes (evaluation_id, version);
CREATE INDEX idx_outcome_recorded_at ON fraud_outcomes (recorded_at);
