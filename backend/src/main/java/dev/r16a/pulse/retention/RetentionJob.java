package dev.r16a.pulse.retention;

import dev.r16a.pulse.common.config.PulseProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Hourly housekeeping. Raw results older than the retention window are folded into hourly rollups and
 * then deleted, in batches, so no long lock is held. A transaction-scoped advisory lock keeps two
 * replicas from doing the same work at once.
 */
@Component
@ConditionalOnProperty(name = "pulse.workers-enabled", matchIfMissing = true)
public class RetentionJob {

    private static final Logger log = LoggerFactory.getLogger(RetentionJob.class);
    private static final int BATCH = 5_000;

    private final JdbcClient jdbc;
    private final TransactionTemplate transactions;
    private final PulseProperties properties;

    public RetentionJob(JdbcClient jdbc, TransactionTemplate transactions, PulseProperties properties) {
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.properties = properties;
    }

    @Scheduled(cron = "0 17 * * * *")
    public void run() {
        Boolean acquired = transactions.execute(status -> lock());
        if (!Boolean.TRUE.equals(acquired)) {
            return;
        }
        Instant now = Instant.now();
        // The cutoff is aligned to an hour so that no hour is partly rolled up and partly raw.
        Instant rawCutoff = now.minus(properties.rawRetentionDays(), ChronoUnit.DAYS).truncatedTo(ChronoUnit.HOURS);
        rollUpAndPrune(rawCutoff);
        Instant rollupCutoff = now.minus(properties.rollupRetentionDays(), ChronoUnit.DAYS);
        deleteOld("check_rollup_hourly", "bucket", rollupCutoff);
        deleteOld("notification_outbox", "created_at", now.minus(30, ChronoUnit.DAYS));
        deleteOld("login_throttle", "window_start", now.minus(1, ChronoUnit.DAYS));
        log.info("Retention pass finished");
    }

    private Boolean lock() {
        return jdbc.sql("select pg_try_advisory_xact_lock(hashtext('pulse-retention'))")
                .query(Boolean.class)
                .single();
    }

    /**
     * Rolls up whole hours and deletes their raw rows in one statement. Batches are chosen as
     * (monitor, hour) pairs, never as raw rows, so an hour is always rolled up in full. The insert and
     * the delete share one snapshot, so a row is deleted only when its hour was written.
     */
    private void rollUpAndPrune(Instant rawCutoff) {
        while (true) {
            Integer touched = transactions.execute(status -> jdbc.sql("""
                            with hours as (
                                select distinct monitor_id, date_trunc('hour', checked_at) as bucket
                                from check_result where checked_at < :cutoff limit :batch
                            ),
                            rolled as (
                                insert into check_rollup_hourly
                                    (monitor_id, bucket, total, failures, degraded, min_ms, avg_ms, p95_ms, max_ms)
                                select c.monitor_id, h.bucket, count(*),
                                       count(*) filter (where c.status = 'DOWN'),
                                       count(*) filter (where c.status = 'DEGRADED'),
                                       min(c.latency_ms), round(avg(c.latency_ms))::int,
                                       round(percentile_cont(0.95) within group (order by c.latency_ms))::int,
                                       max(c.latency_ms)
                                from check_result c join hours h
                                  on c.monitor_id = h.monitor_id
                                 and c.checked_at >= h.bucket and c.checked_at < h.bucket + interval '1 hour'
                                group by c.monitor_id, h.bucket
                                returning 1
                            )
                            delete from check_result c using hours h
                            where c.monitor_id = h.monitor_id
                              and c.checked_at >= h.bucket and c.checked_at < h.bucket + interval '1 hour'
                              and c.checked_at < :cutoff
                            """)
                    .param("cutoff", dev.r16a.pulse.common.db.Sql.ts(rawCutoff), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                    .param("batch", BATCH / 10)
                    .update());
            if (touched == null || touched == 0) {
                return;
            }
        }
    }

    /** Deletes in batches. The table and column names are constants in this class, never user input. */
    private void deleteOld(String table, String column, Instant before) {
        String sql = "delete from " + table + " where ctid in (select ctid from " + table
                + " where " + column + " < :before limit " + BATCH + ")";
        while (true) {
            Integer deleted = transactions.execute(status -> jdbc.sql(sql).param("before", dev.r16a.pulse.common.db.Sql.ts(before), java.sql.Types.TIMESTAMP_WITH_TIMEZONE).update());
            if (deleted == null || deleted == 0) {
                return;
            }
        }
    }
}
