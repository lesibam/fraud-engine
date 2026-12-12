package com.druzod.fraud.engine.domain.port;

import com.druzod.fraud.engine.domain.model.Evaluation;

/** Outbound port: publish a flag notification for a flagged evaluation. Called by the outbox relay after commit (see ADR 0004). At-least-once: consumers dedupe on evaluationId. */
public interface FlagPublisherPort {
    void publish(Evaluation evaluation);
}
