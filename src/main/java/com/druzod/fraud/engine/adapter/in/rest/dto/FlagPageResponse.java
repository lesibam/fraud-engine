package com.druzod.fraud.engine.adapter.in.rest.dto;

import com.druzod.fraud.engine.domain.port.FlagPage;

import java.util.List;

/** Keyset-paginated flag list. {@code nextCursor} is null when there are no more pages. */
public record FlagPageResponse(List<FlagResponse> items, String nextCursor, boolean hasMore) {
    public static FlagPageResponse from(FlagPage page) {
        return new FlagPageResponse(
                page.items().stream().map(FlagResponse::from).toList(),
                page.nextCursor().orElse(null),
                page.hasMore());
    }
}
