package dev.r16a.pulse.monitor;

import org.springframework.scheduling.support.CronExpression;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Next run times for interval and cron schedules. Cron uses Spring's six field syntax with
 * seconds first, and it is evaluated in the monitor's own time zone.
 */
public final class Schedules {

    /** Upper bound on the random delay added to interval runs, so checks spread out without drifting. */
    static final long MAX_JITTER_MILLIS = 5_000;
    private static final SecureRandom RANDOM = new SecureRandom();

    private Schedules() {
    }

    public static Instant nextInterval(int intervalSeconds, Instant from, boolean withJitter) {
        long jitter = 0;
        if (withJitter) {
            long cap = Math.min(MAX_JITTER_MILLIS, Duration.ofSeconds(intervalSeconds).toMillis() / 20);
            jitter = cap <= 0 ? 0 : (long) (RANDOM.nextDouble() * cap);
        }
        return from.plusSeconds(intervalSeconds).plusMillis(jitter);
    }

    public static Instant nextCron(String expression, String zone, Instant from) {
        ZonedDateTime next = parse(expression).next(ZonedDateTime.ofInstant(from, ZoneId.of(zone)));
        if (next == null) {
            throw new IllegalArgumentException("The cron expression never fires.");
        }
        return next.toInstant();
    }

    public static List<Instant> nextRuns(String expression, String zone, Instant from, int count) {
        List<Instant> out = new ArrayList<>();
        ZonedDateTime cursor = ZonedDateTime.ofInstant(from, ZoneId.of(zone));
        CronExpression cron = parse(expression);
        for (int i = 0; i < count; i++) {
            ZonedDateTime next = cron.next(cursor);
            if (next == null) {
                break;
            }
            out.add(next.toInstant());
            cursor = next;
        }
        return out;
    }

    public static CronExpression parse(String expression) {
        try {
            return CronExpression.parse(expression.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("The cron expression is not valid. Use six fields: second minute hour day month weekday.");
        }
    }

    public static ZoneId zone(String zone) {
        try {
            return ZoneId.of(zone);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("The time zone is not recognised. Use a name such as Europe/Rome.");
        }
    }
}
