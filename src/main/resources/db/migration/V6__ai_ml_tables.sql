-- Stage 4/6: versioned runtime AI configuration (append-only; latest row wins).
CREATE TABLE ai_runtime_config (
    config_version             integer PRIMARY KEY,
    ml_enabled                 boolean NOT NULL,
    ml_mode                    varchar(16) NOT NULL CHECK (ml_mode IN ('OFF', 'SHADOW', 'ACTIVE')),
    analyst_enabled            boolean NOT NULL,
    anomaly_enabled            boolean NOT NULL,
    model_version              varchar(64) NOT NULL,
    feature_schema_version     varchar(64) NOT NULL,
    minimum_confidence         double precision NOT NULL,
    review_band_only           boolean NOT NULL,
    fail_open                  boolean NOT NULL,
    updated_by                 varchar(150) NOT NULL,
    updated_at                 timestamptz NOT NULL DEFAULT now()
);

-- ML score + the exact feature snapshot it was computed from (replay/training).
CREATE TABLE ml_score (
    evaluation_id            uuid PRIMARY KEY REFERENCES evaluation (id) ON DELETE CASCADE,
    fraud_probability        double precision NOT NULL,
    model_version            varchar(64) NOT NULL,
    feature_schema_version   varchar(64) NOT NULL,
    scoring_config_version   integer NOT NULL,
    features                 jsonb NOT NULL DEFAULT '{}'::jsonb,
    contributions            jsonb NOT NULL DEFAULT '{}'::jsonb,
    created_at               timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX idx_ml_score_model ON ml_score (model_version, created_at);

-- Analyst copilot output, stored separately from the fraud decision.
CREATE TABLE analyst_summary (
    id             uuid PRIMARY KEY,
    evaluation_id  uuid NOT NULL REFERENCES evaluation (id) ON DELETE CASCADE,
    provider       varchar(64) NOT NULL,
    model          varchar(128) NOT NULL,
    summary        jsonb NOT NULL,
    generated_at   timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX idx_analyst_summary_evaluation ON analyst_summary (evaluation_id, generated_at DESC);
