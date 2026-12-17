-- Phase B2/C: cross-customer + profile declarative rules, seeded disabled/SHADOW
-- (specs in declarative-rules.yaml). Enable via admin API after shadow measurement.
INSERT INTO rule_definition (rule_id, version, enabled, mode, params, updated_by) VALUES
    ('merchant-velocity-anomaly', 1, false, 'SHADOW', '{"minCount":50}'::jsonb, 'system'),
    ('shared-device-indicator',   1, false, 'SHADOW', '{"minCustomers":3}'::jsonb, 'system'),
    ('unusual-country-share',     1, false, 'SHADOW', '{"maxShare":0.1,"minHistory":5}'::jsonb, 'system'),
    ('beneficiary-concentration', 1, false, 'SHADOW', '{"minShare":0.8,"minSum":20000}'::jsonb, 'system')
ON CONFLICT (rule_id) DO NOTHING;
