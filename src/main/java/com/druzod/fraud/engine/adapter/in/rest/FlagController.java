package com.druzod.fraud.engine.adapter.in.rest;

import com.druzod.fraud.engine.adapter.in.rest.dto.CustomerRiskSummaryResponse;
import com.druzod.fraud.engine.adapter.in.rest.dto.FlagPageResponse;
import com.druzod.fraud.engine.adapter.in.rest.dto.FlagResponse;
import com.druzod.fraud.engine.application.usecase.CustomerRiskSummaryUseCase;
import com.druzod.fraud.engine.application.usecase.SearchFlagsUseCase;
import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.Decision;
import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.port.FlagQuery;
import com.druzod.fraud.engine.domain.rule.RuleId;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

/**
 * GET /flags, GET /flags/{flagId}, GET /customers/{customerId}/risk-summary (§8).
 *
 * <p>Limit clamping (1..200) is owned by the {@link FlagQuery} constructor.
 * {@code from > to} is rejected here (400 via IllegalArgumentException handler);
 * an invalid cursor raised by persistence is an IllegalArgumentException mentioning
 * "cursor" and also maps to 400.
 *
 * <p><b>GET /flags/{flagId}:</b> direct by-id lookup via
 * {@code SearchFlagsUseCase.findById} (contract amended post-Phase-1; see
 * docs/contract-change-requests.md — resolved).
 */
@RestController
@RequestMapping("/api/v1")
public class FlagController {

    private final SearchFlagsUseCase searchFlagsUseCase;
    private final CustomerRiskSummaryUseCase customerRiskSummaryUseCase;

    public FlagController(SearchFlagsUseCase searchFlagsUseCase,
                          CustomerRiskSummaryUseCase customerRiskSummaryUseCase) {
        this.searchFlagsUseCase = searchFlagsUseCase;
        this.customerRiskSummaryUseCase = customerRiskSummaryUseCase;
    }

    @GetMapping("/flags")
    public FlagPageResponse searchFlags(
            @RequestParam(required = false) String customerId,
            @RequestParam(required = false) String ruleId,
            @RequestParam(required = false) Severity minSeverity,
            @RequestParam(required = false) Decision decision,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "false") boolean includeShadow,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int limit) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new IllegalArgumentException("from must be before or equal to to");
        }
        FlagQuery query = new FlagQuery(
                Optional.ofNullable(customerId).map(CustomerId::new),
                Optional.ofNullable(ruleId).map(RuleId::new),
                Optional.ofNullable(minSeverity),
                Optional.ofNullable(decision),
                Optional.ofNullable(from),
                Optional.ofNullable(to),
                includeShadow,
                Optional.ofNullable(cursor),
                limit);
        return FlagPageResponse.from(searchFlagsUseCase.handle(query));
    }

    @GetMapping("/flags/{flagId}")
    public FlagResponse getFlag(@PathVariable String flagId) {
        UUID id = UUID.fromString(flagId);
        return searchFlagsUseCase.findById(id)
                .map(FlagResponse::from)
                .orElseThrow(() -> new NoSuchElementException("Flag not found: " + flagId));
    }

    @GetMapping("/customers/{customerId}/risk-summary")
    public CustomerRiskSummaryResponse riskSummary(
            @PathVariable String customerId,
            @RequestParam(defaultValue = "P30D") String window) {
        Duration duration;
        try {
            duration = Duration.parse(window);
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("window must be an ISO-8601 duration, e.g. P30D", ex);
        }
        var summary = customerRiskSummaryUseCase.handle(new CustomerId(customerId), duration);
        return CustomerRiskSummaryResponse.from(summary, window);
    }
}
