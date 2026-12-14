-- Catalogue adoption set (ChatGPT rule catalogue gap analysis, 2026-12-14):
-- declarative rules expressible with current signals, seeded disabled/SHADOW.
-- Enable per-rule via the admin API only after shadow measurement.
INSERT INTO rule_definition (rule_id, version, enabled, mode, params, updated_by) VALUES
    ('unusual-transaction-time',     1, false, 'SHADOW', '{}'::jsonb, 'system'),
    ('dormant-account-activity',     1, false, 'SHADOW', '{"minMinutes":20160}'::jsonb, 'system'),
    ('geographic-velocity',          1, false, 'SHADOW', '{"minCountries":3}'::jsonb, 'system'),
    ('card-testing-indicator',       1, false, 'SHADOW', '{"maxAmount":10}'::jsonb, 'system'),
    ('unusual-channel',              1, false, 'SHADOW', '{}'::jsonb, 'system'),
    ('duplicate-transaction-indicator', 1, false, 'SHADOW', '{}'::jsonb, 'system'),
    ('card-not-present-anomaly',     1, false, 'SHADOW', '{"multiplier":3}'::jsonb, 'system'),
    ('round-amount-high-value',      1, false, 'SHADOW', '{"minAmount":10000}'::jsonb, 'system')
ON CONFLICT (rule_id) DO NOTHING;
