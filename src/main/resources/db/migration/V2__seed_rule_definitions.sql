-- Seed all 8 rules with §6 defaults. ON CONFLICT DO NOTHING so re-runs are safe.
INSERT INTO rule_definition (rule_id, version, enabled, mode, params, updated_by) VALUES
    ('amount-threshold',          1, true, 'ACTIVE', '{"thresholds":{"ZAR":25000,"USD":1500,"EUR":1400},"default":1500}'::jsonb, 'system'),
    ('velocity-count',            1, true, 'ACTIVE', '{"window":"PT10M","maxCount":5}'::jsonb, 'system'),
    ('velocity-amount',           1, true, 'ACTIVE', '{"window":"PT1H","maxAmount":50000,"currency":"ZAR"}'::jsonb, 'system'),
    ('impossible-travel',         1, true, 'ACTIVE', '{"minTravelTime":"PT2H","exemptCountries":["ZA","LS","SZ"]}'::jsonb, 'system'),
    ('spending-spike',            1, true, 'ACTIVE', '{"window":"P30D","multiplier":8,"minHistoryCount":10}'::jsonb, 'system'),
    ('new-merchant-high-value',   1, true, 'ACTIVE', '{"minAmount":5000,"currency":"ZAR"}'::jsonb, 'system'),
    ('blocklist',                 1, true, 'ACTIVE', '{"merchants":[],"countries":["KP","IR"],"mccs":["7995"]}'::jsonb, 'system'),
    ('structuring',               1, true, 'ACTIVE', '{"window":"PT24H","threshold":25000,"bandPercent":10,"minCount":3,"currency":"ZAR"}'::jsonb, 'system')
ON CONFLICT (rule_id) DO NOTHING;
