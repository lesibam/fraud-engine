package com.druzod.fraud.engine.domain.model;

/** Auth/attempt event kinds (Phase B1, fraud.auth.attempts.v1). */
public enum AuthEventType {
    LOGIN_FAILED,
    LOGIN_SUCCESS,
    PAYMENT_FAILED,
    PASSWORD_RESET,
    DEVICE_REGISTERED,
    PROFILE_CHANGED,
    BENEFICIARY_ADDED,
    SIM_CHANGED
}
