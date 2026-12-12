package com.druzod.fraud.engine.domain.model;

import com.druzod.fraud.engine.domain.rule.RuleDefinition;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.Objects;
import java.util.StringJoiner;

/**
 * Identifies the exact rule configuration an evaluation ran under.
 * Hash of enabled rule ids + versions + params.
 */
public record RulesetVersion(String value) {
    public RulesetVersion {
        Objects.requireNonNull(value, "value");
        if (value.isBlank()) {
            throw new IllegalArgumentException("RulesetVersion value must be non-blank");
        }
    }

    public static RulesetVersion from(Collection<RuleDefinition> definitions) {
        Objects.requireNonNull(definitions, "definitions");
        var sorted = definitions.stream()
                .sorted(Comparator.comparing(d -> d.ruleId().value()))
                .toList();
        var joiner = new StringJoiner(";");
        for (var definition : sorted) {
            var paramsJoiner = new StringJoiner(",", "{", "}");
            definition.params().entrySet().stream()
                    .sorted(java.util.Map.Entry.comparingByKey())
                    .forEach(e -> paramsJoiner.add(e.getKey() + "=" + String.valueOf(e.getValue())));
            joiner.add(definition.ruleId().value() + "@" + definition.version()
                    + ":" + definition.enabled() + ":" + definition.mode() + ":" + paramsJoiner);
        }
        try {
            var digest = MessageDigest.getInstance("SHA-256")
                    .digest(joiner.toString().getBytes(StandardCharsets.UTF_8));
            return new RulesetVersion(HexFormat.of().formatHex(digest).substring(0, 16));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
