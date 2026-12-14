package com.druzod.fraud.engine.adapter.out.persistence.adapter;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/**
 * Keyset cursor codec for flag search (extracted from EvaluationPersistenceAdapter, AUD-05).
 *
 * <p>Format (opaque to callers): base64url (no padding) of the UTF-8 string
 * {@code "<createdAtEpochMilli>|<flagId>"} for the last flag of the previous page, interpreted as
 * {@code (fraud_flag.created_at, fraud_flag.id) < (cursorInstant, cursorId)} matching
 * {@code ORDER BY created_at DESC, id DESC}. Because the cursor carries epoch <i>milli</i>seconds,
 * {@code created_at} values written by the adapter are truncated to milliseconds so truncation
 * is lossless. A malformed cursor is rejected with {@link IllegalArgumentException}.</p>
 */
final class CursorCodec {

    record Cursor(Instant createdAt, UUID id) {
    }

    private CursorCodec() {
    }

    static String encode(Instant createdAt, UUID flagId) {
        String raw = createdAt.toEpochMilli() + "|" + flagId;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    static Cursor decode(String cursor) {
        try {
            String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            String[] parts = raw.split("\\|", -1);
            if (parts.length != 2) {
                throw new IllegalArgumentException("Invalid cursor");
            }
            long epochMilli = Long.parseLong(parts[0]);
            return new Cursor(Instant.ofEpochMilli(epochMilli), UUID.fromString(parts[1]));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid cursor: " + cursor, e);
        }
    }
}
