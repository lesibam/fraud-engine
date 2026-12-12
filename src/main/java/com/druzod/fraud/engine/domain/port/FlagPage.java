package com.druzod.fraud.engine.domain.port;

import java.util.List;
import java.util.Optional;

public record FlagPage(List<FlagView> items, Optional<String> nextCursor, boolean hasMore) {
    public FlagPage {
        items = List.copyOf(items);
        nextCursor = nextCursor == null ? Optional.empty() : nextCursor;
    }
}
