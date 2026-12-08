package dev.r16a.pulse.schedule;

import dev.r16a.pulse.check.CheckOutcome;
import dev.r16a.pulse.monitor.Monitor;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StateMachineTest {

    @Test
    void aSingleFailureDoesNotAlertButAsksForAQuickRecheck() {
        StateMachine.Result r = StateMachine.apply(Monitor.State.UP, 0, 3, CheckOutcome.Status.DOWN, 2, 1);
        assertEquals(Monitor.State.UP, r.state());
        assertNull(r.event());
        assertTrue(r.recheckSoon());
    }

    @Test
    void reachingTheThresholdRaisesOneDownEvent() {
        StateMachine.Result first = StateMachine.apply(Monitor.State.UP, 1, 0, CheckOutcome.Status.DOWN, 2, 1);
        assertEquals(Monitor.State.DOWN, first.state());
        assertEquals(StateMachine.Event.DOWN, first.event());

        StateMachine.Result again = StateMachine.apply(Monitor.State.DOWN, 2, 0, CheckOutcome.Status.DOWN, 2, 1);
        assertNull(again.event(), "a monitor that stays down must not alert on every check");
    }

    @Test
    void recoveryNeedsTheConfiguredNumberOfSuccesses() {
        StateMachine.Result r = StateMachine.apply(Monitor.State.DOWN, 0, 0, CheckOutcome.Status.UP, 2, 2);
        assertEquals(Monitor.State.DOWN, r.state());
        assertNull(r.event());

        StateMachine.Result back = StateMachine.apply(Monitor.State.DOWN, 0, 1, CheckOutcome.Status.UP, 2, 2);
        assertEquals(Monitor.State.UP, back.state());
        assertEquals(StateMachine.Event.RECOVERED, back.event());
    }

    @Test
    void degradedRaisesItsOwnEventOnce() {
        StateMachine.Result first = StateMachine.apply(Monitor.State.UP, 0, 0, CheckOutcome.Status.DEGRADED, 2, 1);
        assertEquals(StateMachine.Event.DEGRADED, first.event());
        StateMachine.Result second = StateMachine.apply(Monitor.State.DEGRADED, 0, 1, CheckOutcome.Status.DEGRADED, 2, 1);
        assertNull(second.event());
    }
}
