package com.druzod.fraud.engine.adapter.in.rest;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Objects;

/** Resolves the acting principal name for audit fields; falls back to {@code "api"} (local profile has no auth). */
final class ActorResolver {

    private ActorResolver() {
    }

    static String actor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated()) {
            String name = authentication.getName();
            if (name != null && !name.isBlank() && !"anonymousUser".equals(name)) {
                return name;
            }
        }
        return "api";
    }

    /** Visible for tests / callers that pass a nullable authentication. */
    static String actorOr(Authentication authentication) {
        if (authentication != null && authentication.isAuthenticated()
                && Objects.nonNull(authentication.getName())
                && !authentication.getName().isBlank()
                && !"anonymousUser".equals(authentication.getName())) {
            return authentication.getName();
        }
        return "api";
    }
}
