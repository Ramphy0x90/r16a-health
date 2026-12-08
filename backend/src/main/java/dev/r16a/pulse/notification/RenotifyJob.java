package dev.r16a.pulse.notification;

import dev.r16a.pulse.monitor.Monitor;
import dev.r16a.pulse.monitor.MonitorRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Repeats the DOWN alert for monitors that stay down longer than their renotify interval. The rows
 * are locked with SKIP LOCKED while the outbox message is written and last_notified_at is moved, so
 * a repeat is queued once per interval even with several replicas.
 */
@Component
@ConditionalOnProperty(name = "pulse.workers-enabled", matchIfMissing = true)
public class RenotifyJob {

    private final JdbcClient jdbc;
    private final MonitorRepository monitors;
    private final NotificationService notifications;
    private final TransactionTemplate transactions;

    public RenotifyJob(JdbcClient jdbc, MonitorRepository monitors, NotificationService notifications,
                       TransactionTemplate transactions) {
        this.jdbc = jdbc;
        this.monitors = monitors;
        this.notifications = notifications;
        this.transactions = transactions;
    }

    @Scheduled(fixedDelay = 60_000)
    public void run() {
        Instant now = Instant.now();
        transactions.executeWithoutResult(status -> {
            List<UUID> due = jdbc.sql("""
                            select m.id from monitor m
                            join incident i on i.monitor_id = m.id and i.resolved_at is null
                            where m.state = 'DOWN' and m.paused = false and m.renotify_minutes is not null
                              and (m.last_notified_at is null
                                   or m.last_notified_at + make_interval(mins => m.renotify_minutes) <= :now)
                            for update of m skip locked
                            """)
                    .param("now", dev.r16a.pulse.common.db.Sql.ts(now), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                    .query(UUID.class)
                    .list();
            for (UUID id : due) {
                Monitor m = monitors.findById(id).orElse(null);
                if (m == null) {
                    continue;
                }
                Instant since = m.getStateSince() == null ? now : m.getStateSince();
                String link = "/monitors/" + m.getId();
                notifications.enqueue(m, "DOWN_REMINDER",
                        NotificationMessages.stillDown(m.getName(), Duration.between(since, now), link), now);
                m.setLastNotifiedAt(now);
            }
        });
    }
}
