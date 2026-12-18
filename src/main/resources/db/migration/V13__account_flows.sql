-- Phase D: account flow ingestion (fraud.account.flows.v1) + seeded SHADOW rules
-- (pass-through/balance-depletion/beneficiary-surge/merchant-refund/merchant-chargeback).
CREATE TABLE account_flow (
    event_id     UUID PRIMARY KEY,
    customer_id  VARCHAR(64) NOT NULL,
    flow_type    VARCHAR(16) NOT NULL,
    amount       NUMERIC(19,4) NOT NULL,
    currency     CHAR(3) NOT NULL,
    merchant_id  VARCHAR(64),
    balance_after NUMERIC(19,4),
    occurred_at  TIMESTAMPTZ NOT NULL,
    ingested_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_account_flow_customer_occurred ON account_flow (customer_id, occurred_at DESC);
CREATE INDEX idx_account_flow_merchant_occurred ON account_flow (merchant_id, occurred_at DESC)
    WHERE merchant_id IS NOT NULL;

INSERT INTO rule_definition (rule_id, version, enabled, mode, params, updated_by) VALUES
    ('pass-through-activity',       1, false, 'SHADOW', '{"minInflow":50000,"minOutflow":40000}'::jsonb, 'system'),
    ('balance-depletion',           1, false, 'SHADOW', '{"minRatio":0.8}'::jsonb, 'system'),
    ('beneficiary-sender-surge',    1, false, 'SHADOW', '{"minSenders":10}'::jsonb, 'system'),
    ('merchant-refund-anomaly',     1, false, 'SHADOW', '{"minRatio":0.3,"minCount":20}'::jsonb, 'system'),
    ('merchant-chargeback-anomaly', 1, false, 'SHADOW', '{"minCount":5}'::jsonb, 'system')
ON CONFLICT (rule_id) DO NOTHING;
