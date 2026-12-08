package dev.r16a.pulse.check;

import dev.r16a.pulse.monitor.MonitorSpecs.Assertions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AssertionRulesTest {

    private static Assertions assertions(String bodyContains, boolean caseSensitive, Integer maxMs) {
        return new Assertions(bodyContains, null, caseSensitive, null, null, null, null, null, maxMs);
    }

    @Test
    void bodyMatchIgnoresCaseUnlessAskedNotTo() {
        assertTrue(AssertionRules.bodyContainsHolds(assertions("ready", false, null), "The service is READY"));
        assertFalse(AssertionRules.bodyContainsHolds(assertions("ready", true, null), "The service is READY"));
    }

    @Test
    void latencyLimitIsInclusive() {
        assertTrue(AssertionRules.latencyHolds(assertions(null, false, 500), 500));
        assertFalse(AssertionRules.latencyHolds(assertions(null, false, 500), 501));
    }
}
