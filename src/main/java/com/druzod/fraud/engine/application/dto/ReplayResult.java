package com.druzod.fraud.engine.application.dto;

/** matched = transactions in window; evaluated = engine runs (0 on dryRun); inserted = new evaluation rows. */
public record ReplayResult(long matched, long evaluated, long inserted, boolean dryRun) {
}
