package dev.r16a.pulse.schedule;

import dev.r16a.pulse.check.CheckOutcome;
import dev.r16a.pulse.monitor.Monitor;

/**
 * Turns one check result into the next monitor state. It is pure, so every transition can be tested
 * without a database.
 *
 * A monitor goes DOWN only after {@code failureThreshold} consecutive failures, and it recovers only
 * after {@code recoveryThreshold} consecutive successes. Events are returned only on transitions,
 * so one incident produces one alert, not one alert per failed check.
 */
public final class StateMachine {

    /** Delay before the immediate re-check that follows a first failure. */
    public static final long RECHECK_SECONDS = 10;

    public enum Event { DOWN, RECOVERED, DEGRADED }

    public record Result(Monitor.State state, int failures, int successes, Event event, boolean recheckSoon) {
        public boolean changed(Monitor.State before) {
            return state != before;
        }
    }

    private StateMachine() {
    }

    public static Result apply(Monitor.State state, int failures, int successes, CheckOutcome.Status outcome,
                               int failureThreshold, int recoveryThreshold) {
        switch (outcome) {
            case UP, DEGRADED -> {
                int wins = successes + 1;
                if (state == Monitor.State.DOWN) {
                    if (wins >= recoveryThreshold) {
                        Monitor.State next = outcome == CheckOutcome.Status.UP ? Monitor.State.UP : Monitor.State.DEGRADED;
                        return new Result(next, 0, 0, Event.RECOVERED, false);
                    }
                    return new Result(Monitor.State.DOWN, 0, wins, null, false);
                }
                if (outcome == CheckOutcome.Status.DEGRADED) {
                    Event event = state == Monitor.State.DEGRADED ? null : Event.DEGRADED;
                    return new Result(Monitor.State.DEGRADED, 0, wins, event, false);
                }
                return new Result(Monitor.State.UP, 0, wins, null, false);
            }
            case DOWN -> {
                int losses = failures + 1;
                if (losses >= failureThreshold) {
                    if (state == Monitor.State.DOWN) {
                        return new Result(Monitor.State.DOWN, losses, 0, null, false);
                    }
                    return new Result(Monitor.State.DOWN, losses, 0, Event.DOWN, false);
                }
                // A first failure is confirmed quickly instead of waiting a full interval.
                return new Result(state, losses, 0, null, state != Monitor.State.DOWN);
            }
            default -> throw new IllegalStateException("unknown outcome");
        }
    }
}
