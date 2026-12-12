package com.druzod.fraud.engine.adapter.in.rest.dto;

import com.druzod.fraud.engine.application.dto.ReplayResult;

/** REST view of the application {@link ReplayResult}. */
public record ReplayResultResponse(long matched, long evaluated, long inserted, boolean dryRun) {
    public static ReplayResultResponse from(ReplayResult result) {
        return new ReplayResultResponse(result.matched(), result.evaluated(), result.inserted(), result.dryRun());
    }
}
