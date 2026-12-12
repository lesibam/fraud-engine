package com.druzod.fraud.engine.domain.model;

import java.util.Objects;
import java.util.UUID;

public record EvaluationId(UUID value) {
    public EvaluationId {
        Objects.requireNonNull(value, "value");
    }

    public static EvaluationId of(String s) {
        return new EvaluationId(UUID.fromString(s));
    }
}
