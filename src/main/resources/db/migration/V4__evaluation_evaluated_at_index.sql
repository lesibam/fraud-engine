-- hitStats/summarise aggregate over evaluated_at windows (GET /rules, /stats/rule-hits).
-- Without this, window aggregates seq-scan the whole evaluation table.
CREATE INDEX idx_evaluation_evaluated_at ON evaluation (evaluated_at DESC);
