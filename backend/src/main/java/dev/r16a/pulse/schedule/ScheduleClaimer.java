package dev.r16a.pulse.schedule;

import dev.r16a.pulse.maintenance.MaintenanceService;
import dev.r16a.pulse.monitor.Schedules;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Claims monitors that are due, moves their next run time forward, and returns what to do with each.
 * The claim is a short transaction with SKIP LOCKED, so several replicas never run the same monitor,
 * and the check itself happens after the lock is released.
 */
@Component
public class ScheduleClaimer {

    public enum Action { RUN, SKIP_MAINTENANCE, MISSED_HEARTBEAT }

    public record Claim(UUID id, Action action) {
    }

    private record Row(UUID id, UUID userId, UUID folderId, String type, String mode, String scheduleType,
                       Integer intervalSeconds, String cron, String zone, Integer graceSeconds) {
    }

    private final JdbcClient jdbc;
    private final MaintenanceService maintenance;
    private final TransactionTemplate transactions;

    public ScheduleClaimer(JdbcClient jdbc, MaintenanceService maintenance, TransactionTemplate transactions) {
        this.jdbc = jdbc;
        this.maintenance = maintenance;
        this.transactions = transactions;
    }

    public List<Claim> claimDue(Instant now, int limit) {
        return transactions.execute(status -> {
            List<Row> rows = jdbc.sql("""
                            select id, user_id, folder_id, type, heartbeat_mode, schedule_type, interval_seconds,
                                   cron_expression, cron_zone, heartbeat_grace_seconds
                            from monitor
                            where paused = false and next_run_at <= :now
                            order by next_run_at
                            limit :limit
                            for update skip locked
                            """)
                    .param("now", dev.r16a.pulse.common.db.Sql.ts(now), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                    .param("limit", limit)
                    .query((rs, n) -> new Row(rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class),
                            rs.getObject("folder_id", UUID.class), rs.getString("type"), rs.getString("heartbeat_mode"),
                            rs.getString("schedule_type"), (Integer) rs.getObject("interval_seconds"),
                            rs.getString("cron_expression"), rs.getString("cron_zone"),
                            (Integer) rs.getObject("heartbeat_grace_seconds")))
                    .list();
            List<Claim> claims = new ArrayList<>();
            for (Row row : rows) {
                boolean push = "HEARTBEAT".equals(row.type()) && "PUSH".equals(row.mode());
                boolean inMaintenance = maintenance.isActive(row.userId(), row.id(), row.folderId(), now);
                Action action;
                Instant next;
                if (push) {
                    action = inMaintenance ? Action.SKIP_MAINTENANCE : Action.MISSED_HEARTBEAT;
                    next = nextExpected(row, now).plusSeconds(row.graceSeconds());
                } else {
                    action = inMaintenance ? Action.SKIP_MAINTENANCE : Action.RUN;
                    next = nextRegular(row, now);
                }
                jdbc.sql("update monitor set next_run_at = :next where id = :id")
                        .param("next", dev.r16a.pulse.common.db.Sql.ts(next), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                        .param("id", row.id())
                        .update();
                claims.add(new Claim(row.id(), action));
            }
            return claims;
        });
    }

    static Instant nextRegular(Row row, Instant from) {
        if ("CRON".equals(row.scheduleType())) {
            return Schedules.nextCron(row.cron(), row.zone(), from);
        }
        return Schedules.nextInterval(row.intervalSeconds(), from, true);
    }

    static Instant nextExpected(Row row, Instant from) {
        if ("CRON".equals(row.scheduleType())) {
            return Schedules.nextCron(row.cron(), row.zone(), from);
        }
        return Schedules.nextInterval(row.intervalSeconds(), from, false);
    }
}
