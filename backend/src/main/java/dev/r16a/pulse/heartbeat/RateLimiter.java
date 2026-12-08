package dev.r16a.pulse.heartbeat;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Fixed window counter for the public ping endpoint. It is per replica, which is enough to stop a
 * single client from flooding one pod. The sign in throttle, which must hold across replicas, lives in
 * PostgreSQL instead.
 */
@Component
public class RateLimiter {

    private static final int MAX_KEYS = 100_000;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    public boolean allow(String key, int limit, Duration window) {
        Instant now = Instant.now();
        if (windows.size() > MAX_KEYS) {
            windows.entrySet().removeIf(e -> e.getValue().start.plus(window).isBefore(now));
        }
        Window w = windows.compute(key, (k, existing) -> {
            if (existing == null || existing.start.plus(window).isBefore(now)) {
                return new Window(now, 1);
            }
            return new Window(existing.start, existing.count + 1);
        });
        return w.count <= limit;
    }

    private record Window(Instant start, int count) {
    }
}
