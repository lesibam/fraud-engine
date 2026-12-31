package com.druzod.fraud.engine.domain.rules;

import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.MerchantSenderRef;
import com.druzod.fraud.engine.domain.model.Severity;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;
import com.druzod.fraud.engine.domain.rule.Signal;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Set;

import static com.druzod.fraud.engine.domain.rules.RuleTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

/** AUD-09 mule detection via the beneficiary-network signal. */
class MuleAccountRuleTest {

    private final MuleAccountRule rule = new MuleAccountRule();

    private StubRuleParameters params() {
        return StubRuleParameters.of("window", "PT24H");
    }

    private MerchantSenderRef sender(String customerId, long minutesAgo) {
        return new MerchantSenderRef(new CustomerId(customerId), NOW.minus(Duration.ofMinutes(minutesAgo)));
    }

    private StubCustomerHistory hist(MerchantSenderRef... senders) {
        return StubCustomerHistory.withSignals(NOW, Set.of(), List.of(senders));
    }

    @Test void metadata() {
        assertEquals("mule-account", rule.id().value());
        assertEquals(1, rule.version());
        assertEquals(Set.of(Signal.BENEFICIARY_NETWORK), rule.requiredSignals());
    }

    @Test void firesMediumOnThreeOrMoreUniqueSenders() {
        var h = hist(sender("CUST-1", 30), sender("CUST-2", 60), sender("CUST-3", 90));
        var out = rule.evaluate(ctx(subject("500", "ZAR"), params(), h));
        var fired = assertInstanceOf(RuleOutcome.Fired.class, out);
        assertEquals(Severity.MEDIUM, fired.severity());
        assertEquals(25, fired.score());
        assertEquals(3L, fired.evidence().get("unique_beneficiaries"));
        assertEquals("MER-100", fired.evidence().get("merchant_id"));
        assertEquals("PT24H", fired.evidence().get("window"));
        assertEquals("beneficiary_network", fired.evidence().get("signal"));
        assertTrue(fired.reason().contains("3 unique beneficiaries"));
    }

    @Test void firesMediumOnFourUniqueSenders() {
        var h = hist(sender("CUST-1", 10), sender("CUST-2", 20), sender("CUST-3", 30), sender("CUST-4", 40));
        var out = rule.evaluate(ctx(subject("500", "ZAR"), params(), h));
        var fired = assertInstanceOf(RuleOutcome.Fired.class, out);
        assertEquals(Severity.MEDIUM, fired.severity());
        assertEquals(25, fired.score());
        assertEquals(4L, fired.evidence().get("unique_beneficiaries"));
    }

    @Test void firesLowOnExactlyTwoUniqueSenders() {
        var h = hist(sender("CUST-1", 30), sender("CUST-2", 60));
        var out = rule.evaluate(ctx(subject("500", "ZAR"), params(), h));
        var fired = assertInstanceOf(RuleOutcome.Fired.class, out);
        assertEquals(Severity.LOW, fired.severity());
        assertEquals(10, fired.score());
        assertEquals(2L, fired.evidence().get("unique_beneficiaries"));
        assertTrue(fired.reason().contains("Moderate beneficiary activity"));
    }

    @Test void duplicateSenderCountsOnce() {
        var h = hist(sender("CUST-1", 10), sender("CUST-1", 20), sender("CUST-2", 30));
        var out = rule.evaluate(ctx(subject("500", "ZAR"), params(), h));
        var fired = assertInstanceOf(RuleOutcome.Fired.class, out);
        assertEquals(Severity.LOW, fired.severity());
        assertEquals(2L, fired.evidence().get("unique_beneficiaries"));
    }

    @Test void duplicateSendersStayingBelowTwoUniqueDoNotFire() {
        var h = hist(sender("CUST-1", 10), sender("CUST-1", 20), sender("CUST-1", 30));
        var out = rule.evaluate(ctx(subject("500", "ZAR"), params(), h));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void singleSenderDoesNotFire() {
        var h = hist(sender("CUST-1", 30));
        var out = rule.evaluate(ctx(subject("500", "ZAR"), params(), h));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void emptySendersDoesNotFire() {
        var h = hist();
        var out = rule.evaluate(ctx(subject("500", "ZAR"), params(), h));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void defaultHistoryWithoutBeneficiarySignalDoesNotFire() {
        var out = rule.evaluate(ctx(subject("500", "ZAR"), params(), StubCustomerHistory.empty(NOW)));
        assertInstanceOf(RuleOutcome.NotFired.class, out);
    }

    @Test void missingWindowThrowsWhenFiring() {
        var h = hist(sender("CUST-1", 30), sender("CUST-2", 60), sender("CUST-3", 90));
        assertThrows(RuntimeException.class, () -> rule.evaluate(ctx(subject("500", "ZAR"),
                StubRuleParameters.of(), h)));
    }
}
