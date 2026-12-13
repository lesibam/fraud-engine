-- Persist ingress correlation on the outbox row so the async relay can propagate the
-- caller's correlationId/traceparent onto the outbound flag event (observability plan §4A).
ALTER TABLE flag_outbox ADD COLUMN correlation_id varchar(128);
ALTER TABLE flag_outbox ADD COLUMN traceparent varchar(255);
