package com.druzod.fraud.engine.application.engine;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Log-safe identifiers (QA-D9 / ADR 0006): customer ids must not appear in plain
 * text in logs. {@link #shortHash(String)} renders the first 8 hex chars of the
 * SHA-256 of the value — stable enough to correlate log lines for one customer,
 * not reversible to the id.
 */
public final class LogSafe {

    private LogSafe() {
    }

    public static String shortHash(String value) {
        if (value == null) {
            return "null";
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** Convenience overload for non-null values. */
    public static String shortHash(Object value) {
        return shortHash(Objects.toString(value, null));
    }
}
