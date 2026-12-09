package dev.r16a.pulse.schedule;

import dev.r16a.pulse.check.CheckOutcome;
import dev.r16a.pulse.check.AssertionRules;
import dev.r16a.pulse.common.config.PulseProperties;
import dev.r16a.pulse.events.EventBroadcaster;
import dev.r16a.pulse.folder.FolderService;
import dev.r16a.pulse.incident.Incident;
import dev.r16a.pulse.incident.IncidentService;
import dev.r16a.pulse.monitor.Monitor;
import dev.r16a.pulse.monitor.MonitorMapper;
import dev.r16a.pulse.monitor.MonitorRepository;
import dev.r16a.pulse.notification.NotificationMessages;
import dev.r16a.pulse.notification.NotificationService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/**
 * Stores one check result and applies its consequences in one transaction. The state transition,
 * the result row, the incident, the outbox messages and the certificate alerts. Either all of them
 * are committed or none are, so a state change never happens without its alert.
 */
@Service
public class CheckRecorder {

    private static final String MISSED_REASON = "No ping arrived within the expected schedule and grace period.";

    private final MonitorRepository monitors;
    private final JdbcClient jdbc;
    private final IncidentService incidents;
    private final NotificationService notifications;
    private final FolderService folders;
    private final EventBroadcaster events;
    private final PulseProperties properties;

    public CheckRecorder(MonitorRepository monitors, JdbcClient jdbc, IncidentService incidents,
                         NotificationService notifications, FolderService folders, EventBroadcaster events,
                         PulseProperties properties) {
        this.monitors = monitors;
        this.jdbc = jdbc;
        this.incidents = incidents;
        this.notifications = notifications;
        this.folders = folders;
        this.events = events;
        this.properties = properties;
    }

    @Transactional
    public void record(UUID monitorId, CheckOutcome outcome, Instant now, boolean manual) {
        apply(monitorId, outcome, now, manual);
    }

    private void apply(UUID monitorId, CheckOutcome outcome, Instant now, boolean manual) {
        Monitor m = monitors.findById(monitorId).orElse(null);
        if (m == null) {
            return;
        }
        Monitor.State before = m.getState();
        StateMachine.Result r = StateMachine.apply(before, m.getConsecutiveFailures(), m.getConsecutiveSuccesses(),
                outcome.status(), m.getFailureThreshold(), m.getRecoveryThreshold());
        m.setState(r.state());
        m.setConsecutiveFailures(r.failures());
        m.setConsecutiveSuccesses(r.successes());
        if (r.state() != before || m.getStateSince() == null) {
            m.setStateSince(now);
        }
        m.setLastCheckedAt(now);
        m.setLastLatencyMs(outcome.latencyMs());
        m.setLastError(describe(outcome));
        m.setLastFailedAssertion(outcome.failedAssertion());
        if (outcome.tlsFingerprint() != null) {
            m.setTlsExpiresAt(outcome.tlsExpiresAt());
            m.setTlsFingerprint(outcome.tlsFingerprint());
        }
        if (r.recheckSoon()) {
            Instant soon = now.plusSeconds(StateMachine.RECHECK_SECONDS);
            if (m.getNextRunAt().isAfter(soon)) {
                m.setNextRunAt(soon);
            }
        }
        m.setUpdatedAt(now);
        insertResult(m, outcome, now);

        UUID userId = m.getUserId();
        String path = folders.pathOf(userId, m.getFolderId());
        ZoneId zone = zoneOf(userId);
        String link = properties.publicUrl() + "/monitors/" + m.getId();

        if (r.event() == StateMachine.Event.DOWN) {
            incidents.open(userId, m.getId(), describe(outcome), now);
            m.setLastNotifiedAt(now);
            notifications.enqueue(m, "DOWN",
                    NotificationMessages.down(m.getName(), path, describe(outcome), now, zone, link), now);
        } else if (r.event() == StateMachine.Event.RECOVERED) {
            Incident resolved = incidents.resolve(m.getId(), now);
            Duration downtime = resolved == null ? Duration.ZERO : Duration.between(resolved.getOpenedAt(), now);
            notifications.enqueue(m, "RECOVERED",
                    NotificationMessages.recovered(m.getName(), path, downtime, now, zone, link), now);
        } else if (r.event() == StateMachine.Event.DEGRADED && m.isNotifyDegraded()) {
            notifications.enqueue(m, "DEGRADED",
                    NotificationMessages.degraded(m.getName(), path, describe(outcome), now, zone, link), now);
        }

        certificateAlerts(m, outcome, now, path, zone, link);
        events.monitorChanged(userId, m.getId().toString(), MonitorMapper.displayState(m, false),
                outcome.latencyMs(), now.toString());
    }

    /** Records a push heartbeat that did not ping in time. */
    @Transactional
    public void recordMissed(UUID monitorId, Instant now) {
        apply(monitorId, CheckOutcome.down(MISSED_REASON, null), now, false);
    }

    /** Sends one alert per certificate and threshold. A certificate that is already past a threshold stays quiet. */
    private void certificateAlerts(Monitor m, CheckOutcome outcome, Instant now, String path, ZoneId zone, String link) {
        boolean tlsMonitor = m.getType() == Monitor.Type.TLS;
        if (outcome.tlsExpiresAt() == null || outcome.tlsFingerprint() == null || !(tlsMonitor || m.isTlsAlertsEnabled())) {
            return;
        }
        long daysLeft = Duration.between(now, outcome.tlsExpiresAt()).toDays();
        if (daysLeft < 0) {
            return;
        }
        List<Integer> thresholds = MonitorMapper.tlsDays(m.getTlsAlertDays());
        Integer tightest = null;
        for (int threshold : thresholds) {
            if (daysLeft > threshold) {
                continue;
            }
            int inserted = jdbc.sql("""
                            insert into cert_alert_sent (monitor_id, fingerprint, days, sent_at)
                            values (:monitor, :fp, :days, :now) on conflict do nothing
                            """)
                    .param("monitor", m.getId())
                    .param("fp", outcome.tlsFingerprint())
                    .param("days", threshold)
                    .param("now", dev.r16a.pulse.common.db.Sql.ts(now), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                    .update();
            if (inserted == 1 && (tightest == null || threshold < tightest)) {
                tightest = threshold;
            }
        }
        if (tightest != null) {
            notifications.enqueue(m, "TLS_EXPIRING",
                    NotificationMessages.certificate(m.getName(), path, daysLeft, outcome.tlsExpiresAt(), zone, link), now);
        }
    }

    private void insertResult(Monitor m, CheckOutcome o, Instant now) {
        String status = o.status().name();
        String snippet = o.status() == CheckOutcome.Status.DOWN ? o.bodySnippet() : null;
        jdbc.sql("""
                        insert into check_result (monitor_id, checked_at, status, status_code, latency_ms, failed_assertion,
                                                  error, body_snippet, tls_expires_at, tls_fingerprint)
                        values (:monitor, :at, :status, :code, :latency, :assertion, :error, :snippet, :expires, :fp)
                        """)
                .param("monitor", m.getId())
                .param("at", dev.r16a.pulse.common.db.Sql.ts(now), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                .param("status", status)
                .param("code", o.statusCode())
                .param("latency", o.latencyMs())
                .param("assertion", o.failedAssertion())
                .param("error", o.error())
                .param("snippet", snippet)
                .param("expires", dev.r16a.pulse.common.db.Sql.ts(o.tlsExpiresAt()), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                .param("fp", o.tlsFingerprint())
                .update();
    }

    /** Human text for the monitor row and the alert. Assertion codes become sentences here. */
    static String describe(CheckOutcome o) {
        if (o.error() != null) {
            return o.error();
        }
        if (o.failedAssertion() == null) {
            return null;
        }
        return switch (o.failedAssertion()) {
            case AssertionRules.STATUS -> "The status code was not one of the expected codes" + (o.statusCode() == null ? "." : " (got " + o.statusCode() + ").");
            case AssertionRules.HEADER -> "A response header did not match.";
            case AssertionRules.BODY_CONTAINS -> "The response body did not contain the expected text.";
            case AssertionRules.BODY_NOT_CONTAINS -> "The response body contained text it must not contain.";
            case AssertionRules.JSON_PATH -> "The JSON value did not match.";
            case AssertionRules.MAX_RESPONSE_MS -> "The response was slower than the limit.";
            default -> "An assertion failed.";
        };
    }

    private ZoneId zoneOf(UUID userId) {
        String zone = jdbc.sql("select time_zone from app_user where id = :id")
                .param("id", userId)
                .query(String.class)
                .optional()
                .orElse("UTC");
        try {
            return ZoneId.of(zone);
        } catch (RuntimeException e) {
            return ZoneId.of("UTC");
        }
    }
}
