package com.druzod.fraud.engine.domain.model;

/** ML operating mode. OFF must mean: no model invocation, no decision impact (backward compatible). */
public enum MlMode {
    /** Existing engine operates unchanged; the model is never invoked. */
    OFF,
    /** Model scores are computed and persisted but cannot influence decisions. */
    SHADOW,
    /** Model score contributes to the final decision via the aggregation policy. */
    ACTIVE
}
