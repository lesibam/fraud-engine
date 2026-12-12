package com.druzod.fraud.engine.adapter.in.rest;

import com.druzod.fraud.engine.adapter.in.rest.dto.RuleHitStatsResponse;
import com.druzod.fraud.engine.adapter.in.rest.dto.RuleResponse;
import com.druzod.fraud.engine.adapter.in.rest.dto.RuleUpdateRequest;
import com.druzod.fraud.engine.application.usecase.ManageRulesUseCase;
import com.druzod.fraud.engine.domain.port.RuleHitStats;
import com.druzod.fraud.engine.domain.rule.RuleId;
import com.druzod.fraud.engine.domain.rule.RuleMode;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * GET /rules, PUT /rules/{ruleId}, GET /stats/rule-hits (§8).
 *
 * <p>PUT pre-checks existence via ManageRulesUseCase.get() and throws
 * {@link RuleNotFoundException} (404) when absent, before calling update(). This
 * disambiguates unknown-rule (404) from validation errors (400): any
 * IllegalArgumentException still raised by update() (e.g. bad params) maps to 400
 * by the advice — documented ambiguity, accepted in this lane.
 *
 * <p>Actor is the SecurityContext authentication name, or {@code "api"} when absent
 * (local profile disables security entirely).
 */
@RestController
@RequestMapping("/api/v1")
public class RuleAdminController {

    private final ManageRulesUseCase manageRulesUseCase;

    public RuleAdminController(ManageRulesUseCase manageRulesUseCase) {
        this.manageRulesUseCase = manageRulesUseCase;
    }

    @GetMapping("/rules")
    public List<RuleResponse> listRules(@RequestParam(defaultValue = "P30D") String window) {
        Duration duration = parseWindow(window);
        Map<RuleId, RuleHitStats> stats = manageRulesUseCase.hitStats(duration);
        Map<RuleId, RuleHitStats> safeStats = stats == null ? Map.of() : stats;
        return manageRulesUseCase.list().stream()
                .map(definition -> RuleResponse.from(definition, safeStats.get(definition.ruleId())))
                .toList();
    }

    @PutMapping("/rules/{ruleId}")
    public RuleResponse updateRule(@PathVariable String ruleId,
                                   @Valid @RequestBody RuleUpdateRequest request) {
        RuleId id = new RuleId(ruleId);
        manageRulesUseCase.get(id)
                .orElseThrow(() -> new RuleNotFoundException("Rule not found: " + ruleId));
        Map<String, Object> params = request.params() == null ? Map.of() : request.params();
        var updated = manageRulesUseCase.update(id, request.enabled(),
                RuleMode.valueOf(request.mode()), params, ActorResolver.actor());
        Map<RuleId, RuleHitStats> stats = manageRulesUseCase.hitStats(Duration.parse("P30D"));
        RuleHitStats hitStats = stats == null ? null : stats.get(updated.ruleId());
        return RuleResponse.from(updated, hitStats);
    }

    @GetMapping("/stats/rule-hits")
    public List<RuleHitStatsResponse> ruleHits(@RequestParam(defaultValue = "P30D") String window) {
        Duration duration = parseWindow(window);
        Map<RuleId, RuleHitStats> stats = manageRulesUseCase.hitStats(duration);
        if (stats == null) {
            return List.of();
        }
        return stats.values().stream()
                .sorted(Comparator.comparing(s -> s.ruleId().value()))
                .map(RuleHitStatsResponse::from)
                .toList();
    }

    private static Duration parseWindow(String window) {
        try {
            return Duration.parse(window);
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("window must be an ISO-8601 duration, e.g. P30D", ex);
        }
    }
}
