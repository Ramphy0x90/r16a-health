package dev.r16a.pulse.heartbeat;

import dev.r16a.pulse.check.CheckOutcome;
import dev.r16a.pulse.common.error.ApiException;
import dev.r16a.pulse.monitor.Monitor;
import dev.r16a.pulse.monitor.MonitorRepository;
import dev.r16a.pulse.monitor.MonitorService;
import dev.r16a.pulse.schedule.CheckRecorder;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Handles pings from jobs. The token is looked up by its SHA-256 hash, so the stored token never
 * needs to be decrypted to answer a ping. Unknown and paused cases return the same answer as a valid
 * ping, so the endpoint does not reveal which tokens exist.
 */
@Service
public class HeartbeatService {

    public enum Kind { SUCCESS, START, FAIL }

    static final int MAX_MESSAGE = 1024;
    static final Duration RATE_WINDOW = Duration.ofMinutes(1);

    private final MonitorRepository monitors;
    private final CheckRecorder recorder;
    private final RateLimiter limiter;

    public HeartbeatService(MonitorRepository monitors, CheckRecorder recorder, RateLimiter limiter) {
        this.monitors = monitors;
        this.recorder = recorder;
        this.limiter = limiter;
    }

    @Transactional
    public void ping(String token, Kind kind, String message, String clientAddress) {
        String tokenKey = sha256(token);
        if (!limiter.allow("hb-token:" + tokenKey, 60, RATE_WINDOW)
                || !limiter.allow("hb-ip:" + clientAddress, 120, RATE_WINDOW)) {
            throw ApiException.tooManyRequests("Too many pings. Try again in a minute.");
        }
        Optional<Monitor> found = monitors.findByHeartbeatTokenHash(sha256(token));
        if (found.isEmpty()) {
            return;
        }
        Monitor m = found.get();
        Instant now = Instant.now();
        String clipped = clip(message);
        switch (kind) {
            case START -> m.setHeartbeatLastStartAt(now);
            case SUCCESS -> {
                m.setHeartbeatLastPingAt(now);
                m.setHeartbeatLastMessage(clipped);
                if (!m.isPaused()) {
                    m.setNextRunAt(MonitorService.nextExpected(m, now).plusSeconds(m.getHeartbeatGraceSeconds()));
                    recorder.record(m.getId(), new CheckOutcome(CheckOutcome.Status.UP, null, null, null, null, null, null, null),
                            now, false);
                }
            }
            case FAIL -> {
                m.setHeartbeatLastPingAt(now);
                m.setHeartbeatLastMessage(clipped);
                if (!m.isPaused()) {
                    m.setNextRunAt(MonitorService.nextExpected(m, now).plusSeconds(m.getHeartbeatGraceSeconds()));
                    recorder.record(m.getId(), CheckOutcome.down("The job reported a failure.", null), now, false);
                }
            }
        }
        m.setUpdatedAt(now);
    }

    static String sha256(String value) {
        return MonitorService.sha256Hex(value);
    }

    static String clip(String message) {
        if (message == null) {
            return null;
        }
        String trimmed = message.strip();
        return trimmed.length() <= MAX_MESSAGE ? trimmed : trimmed.substring(0, MAX_MESSAGE);
    }
}
