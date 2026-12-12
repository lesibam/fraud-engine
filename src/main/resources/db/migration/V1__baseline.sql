CREATE TABLE transaction (
    id                    uuid PRIMARY KEY,
    external_id           varchar(128) NOT NULL,
    customer_id           varchar(64)  NOT NULL,
    amount                numeric(19,4) NOT NULL CHECK (amount >= 0),
    currency              char(3)      NOT NULL,
    merchant_id           varchar(64)  NOT NULL,
    merchant_category_code char(4)     NOT NULL,
    country               char(2)      NOT NULL,
    channel               varchar(32)  NOT NULL,
    device_id             varchar(128),
    category              varchar(32)  NOT NULL,
    occurred_at           timestamptz  NOT NULL,
    ingested_at           timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT uq_transaction_external_id UNIQUE (external_id)
);

CREATE INDEX idx_transaction_customer_occurred ON transaction (customer_id, occurred_at DESC);
CREATE INDEX idx_transaction_occurred           ON transaction (occurred_at DESC);

CREATE TABLE evaluation (
    id               uuid PRIMARY KEY,
    transaction_id   uuid NOT NULL REFERENCES transaction (id) ON DELETE CASCADE,
    customer_id      varchar(64) NOT NULL,
    ruleset_version  varchar(32) NOT NULL,
    decision         varchar(16) NOT NULL,
    total_score      smallint    NOT NULL CHECK (total_score BETWEEN 0 AND 100),
    duration_millis  integer     NOT NULL,
    evaluated_at     timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_evaluation_tx_ruleset UNIQUE (transaction_id, ruleset_version)
);

CREATE INDEX idx_evaluation_decision_at ON evaluation (decision, evaluated_at DESC);
CREATE INDEX idx_evaluation_customer_at ON evaluation (customer_id, evaluated_at DESC);

CREATE TABLE fraud_flag (
    id             uuid PRIMARY KEY,
    evaluation_id  uuid NOT NULL REFERENCES evaluation (id) ON DELETE CASCADE,
    transaction_id uuid NOT NULL,
    customer_id    varchar(64) NOT NULL,
    rule_id        varchar(64) NOT NULL,
    rule_version   integer     NOT NULL,
    severity       varchar(16) NOT NULL,
    score          smallint    NOT NULL CHECK (score BETWEEN 0 AND 100),
    reason         text        NOT NULL,
    evidence       jsonb       NOT NULL DEFAULT '{}'::jsonb,
    shadow         boolean     NOT NULL DEFAULT false,
    created_at     timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX idx_flag_created_id    ON fraud_flag (created_at DESC, id DESC);
CREATE INDEX idx_flag_rule_created  ON fraud_flag (rule_id, created_at DESC);
CREATE INDEX idx_flag_customer_created ON fraud_flag (customer_id, created_at DESC);
CREATE INDEX idx_flag_evaluation    ON fraud_flag (evaluation_id);

CREATE TABLE rule_error (
    id             uuid PRIMARY KEY,
    evaluation_id  uuid NOT NULL REFERENCES evaluation (id) ON DELETE CASCADE,
    rule_id        varchar(64) NOT NULL,
    rule_version   integer     NOT NULL,
    message        text        NOT NULL,
    created_at     timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE processed_event (
    event_id     uuid PRIMARY KEY,
    topic        varchar(255) NOT NULL,
    partition    integer      NOT NULL,
    kafka_offset bigint       NOT NULL,
    processed_at timestamptz  NOT NULL DEFAULT now()
);

CREATE INDEX idx_processed_event_at ON processed_event (processed_at);

CREATE TABLE rule_definition (
    rule_id     varchar(64) PRIMARY KEY,
    version     integer     NOT NULL,
    enabled     boolean     NOT NULL DEFAULT true,
    mode        varchar(16) NOT NULL DEFAULT 'ACTIVE',
    params      jsonb       NOT NULL DEFAULT '{}'::jsonb,
    updated_at  timestamptz NOT NULL DEFAULT now(),
    updated_by  varchar(128) NOT NULL DEFAULT 'system'
);

CREATE TABLE rule_definition_audit (
    id          bigserial PRIMARY KEY,
    rule_id     varchar(64) NOT NULL,
    old_value   jsonb,
    new_value   jsonb NOT NULL,
    changed_at  timestamptz NOT NULL DEFAULT now(),
    changed_by  varchar(128) NOT NULL
);
