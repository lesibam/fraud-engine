package com.druzod.fraud.engine.application.engine;

import com.druzod.fraud.engine.domain.model.Decision;
import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.rule.RuleId;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** AUD-02 mandatory-block path + unchanged threshold behaviour. */
class DefaultDecisionPolicyTest {

    private static RuleOutcome.Fired fired(String id, int score) {
        return new RuleOutcome.Fired(new RuleId(id), 1, Severity.CRITICAL, score, "hit", Map.of());
    }

    @Test
    void mandatoryActiveFiringBlocksBelowScoreThreshold() {
        var policy = new DefaultDecisionPolicy(30, 70, ErrorPolicy.FAIL_OPEN, Set.of(new RuleId("blocklist")));
        assertThat(policy.decide(60, List.of(), List.of(fired("blocklist", 60)), Set.of(new RuleId("blocklist"))))
                .isEqualTo(Decision.BLOCK);
        assertThat(policy.decide(0, List.of(), List.of(fired("blocklist", 60)), Set.of(new RuleId("blocklist"))))
                .isEqualTo(Decision.BLOCK);
    }

    @Test
    void mandatoryShadowFiringDoesNotBlock() {
        var policy = new DefaultDecisionPolicy(30, 70, ErrorPolicy.FAIL_OPEN, Set.of(new RuleId("blocklist")));
        // SHADOW: fired but id not in activeRuleIds → score-only path (60 → REVIEW)
        assertThat(policy.decide(60, List.of(), List.of(fired("blocklist", 60)), Set.of()))
                .isEqualTo(Decision.REVIEW);
    }

    @Test
    void thresholdBehaviourUnchangedWithoutMandatory() {
        var policy = new DefaultDecisionPolicy(30, 70, ErrorPolicy.FAIL_OPEN);
        assertThat(policy.decide(70, List.of())).isEqualTo(Decision.BLOCK);
        assertThat(policy.decide(30, List.of())).isEqualTo(Decision.REVIEW);
        assertThat(policy.decide(29, List.of())).isEqualTo(Decision.ALLOW);
    }

    @Test
    void emptyMandatorySetDisablesPath() {
        var policy = new DefaultDecisionPolicy(30, 70, ErrorPolicy.FAIL_OPEN, Set.of());
        assertThat(policy.decide(60, List.of(), List.of(fired("blocklist", 60)), Set.of(new RuleId("blocklist"))))
                .isEqualTo(Decision.REVIEW);
    }
}
