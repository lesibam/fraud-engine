-- Claim lease for the outbox relay: a row is claimed (claimed_at set) by exactly one
-- relay instance via UPDATE ... FOR UPDATE SKIP LOCKED ... RETURNING in a single statement.
-- Rows whose claiming instance crashed before publishing become reclaimable once the
-- claim is older than the lease (2 minutes, enforced in the claim query).
ALTER TABLE flag_outbox ADD COLUMN claimed_at timestamptz;
