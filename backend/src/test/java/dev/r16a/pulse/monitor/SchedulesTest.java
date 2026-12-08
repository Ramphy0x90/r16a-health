package dev.r16a.pulse.monitor;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SchedulesTest {

    @Test
    void intervalWithoutJitterIsExact() {
        Instant from = Instant.parse("2026-12-08T10:00:00Z");
        assertEquals(from.plusSeconds(300), Schedules.nextInterval(300, from, false));
    }

    @Test
    void jitterStaysWithinTheConfiguredBound() {
        Instant from = Instant.parse("2026-12-08T10:00:00Z");
        for (int i = 0; i < 200; i++) {
            Instant next = Schedules.nextInterval(60, from, true);
            long delta = next.toEpochMilli() - from.toEpochMilli() - 60_000;
            assertTrue(delta >= 0 && delta <= Schedules.MAX_JITTER_MILLIS, "jitter " + delta);
        }
    }

    @Test
    void cronRunsAtTheNextMatchInTheMonitorsOwnZone() {
        Instant from = ZonedDateTime.of(2026, 12, 8, 8, 0, 0, 0, ZoneOffset.UTC).toInstant();
        Instant next = Schedules.nextCron("0 0 9 * * *", "Europe/Zurich", from);
        // Nine in the morning in Zurich in December is 08:00 UTC, which is exactly the start time, so the next run is tomorrow.
        assertEquals(Instant.parse("2026-12-09T08:00:00Z"), next);
    }
}
