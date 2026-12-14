-- Seed the declarative (YAML) rules shipped in declarative-rules.yaml.
-- Disabled + SHADOW by default: they can be enabled via the admin API (no redeploy)
-- once shadow-measured, exactly like code rules. ON CONFLICT DO NOTHING for safety.
INSERT INTO rule_definition (rule_id, version, enabled, mode, params, updated_by) VALUES
    ('night-time-high-value',   1, false, 'SHADOW', '{}'::jsonb, 'system'),
    ('high-value-new-merchant', 1, false, 'SHADOW', '{"minAmount":5000}'::jsonb, 'system')
ON CONFLICT (rule_id) DO NOTHING;
