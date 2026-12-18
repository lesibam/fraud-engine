package com.druzod.fraud.engine.domain.model;

/** Account flow kinds (Phase D, fraud.account.flows.v1). */
public enum FlowType {
    CREDIT,
    DEBIT,
    REFUND,
    CHARGEBACK
}
