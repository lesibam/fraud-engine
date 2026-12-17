-- Phase B1: auth/attempt event ingestion (fraud.auth.attempts.v1) + seeded SHADOW rules.
-- event_id is the idempotency key (record == INSERT ON CONFLICT DO NOTHING).
CREATE TABLE auth_attempt (
    event_id    UUID PRIMARY KEY,
    customer_id VARCHAR(64) NOT NULL,
    type        VARCHAR(32) NOT NULL,
    device_id   VARCHAR(128),
    occurred_at TIMESTAMPTZ NOT NULL,
    ingested_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_auth_attempt_customer_occurred ON auth_attempt (customer_id, occurred_at DESC);

-- Seeded disabled/SHADOW (specs in declarative-rules.yaml): enable via admin API
-- only after shadow measurement. Params are the AUD-safe defaults from the specs.
INSERT INTO rule_definition (rule_id, version, enabled, mode, params, updated_by) VALUES
    ('multiple-failed-logins',        1, false, 'SHADOW', '{"minAttempts":5}'::jsonb, 'system'),
    ('failed-payment-burst',          1, false, 'SHADOW', '{"minAttempts":3,"maxAmount":10}'::jsonb, 'system'),
    ('password-reset-then-payment',   1, false, 'SHADOW', '{"minAmount":5000}'::jsonb, 'system'),
    ('new-device-then-payment',       1, false, 'SHADOW', '{"minAmount":5000}'::jsonb, 'system'),
    ('beneficiary-added-then-payment', 1, false, 'SHADOW', '{"minAmount":5000}'::jsonb, 'system')
ON CONFLICT (rule_id) DO NOTHING;
