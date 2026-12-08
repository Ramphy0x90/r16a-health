package dev.r16a.pulse.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Sends queued messages. Rows are leased for two minutes before a send, so a second replica does
 * not pick them up. A failed send is retried with exponential backoff, and after five attempts the
 * row is marked FAILED and kept as the delivery log.
 */
@Component
@ConditionalOnProperty(name = "pulse.workers-enabled", matchIfMissing = true)
public class OutboxWorker {

    private static final Logger log = LoggerFactory.getLogger(OutboxWorker.class);
    static final int MAX_ATTEMPTS = 5;
    static final Duration LEASE = Duration.ofMinutes(2);
    static final Duration BASE_BACKOFF = Duration.ofSeconds(30);
    private static final int BATCH = 20;

    private final JdbcClient jdbc;
    private final ChannelService channels;
    private final TransactionTemplate transactions;

    public OutboxWorker(JdbcClient jdbc, ChannelService channels, TransactionTemplate transactions) {
        this.jdbc = jdbc;
        this.channels = channels;
        this.transactions = transactions;
    }

    public record Row(long id, UUID userId, UUID channelId, String subject, String body, int attempts) {
    }

    @Scheduled(fixedDelay = 5_000)
    public void drain() {
        // A template, not @Transactional on lease(). A self call would skip the proxy and the row lock.
        List<Row> rows = transactions.execute(status -> lease(Instant.now()));
        for (Row row : rows) {
            deliver(row);
        }
    }

    List<Row> lease(Instant now) {
        List<Row> rows = jdbc.sql("""
                        select id, user_id, channel_id, subject, body_text, attempts from notification_outbox
                        where status = 'PENDING' and next_attempt_at <= :now
                        order by id limit :batch for update skip locked
                        """)
                .param("now", dev.r16a.pulse.common.db.Sql.ts(now), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                .param("batch", BATCH)
                .query((rs, n) -> new Row(rs.getLong("id"), rs.getObject("user_id", UUID.class),
                        rs.getObject("channel_id", UUID.class), rs.getString("subject"), rs.getString("body_text"),
                        rs.getInt("attempts")))
                .list();
        for (Row row : rows) {
            jdbc.sql("update notification_outbox set next_attempt_at = :until where id = :id")
                    .param("until", dev.r16a.pulse.common.db.Sql.ts(now.plus(LEASE)), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                    .param("id", row.id())
                    .update();
        }
        return rows;
    }

    void deliver(Row row) {
        Optional<ChannelService.Target> target = channels.target(row.userId(), row.channelId());
        if (target.isEmpty()) {
            finish(row.id(), "FAILED", row.attempts(), "The channel was removed or disabled.");
            return;
        }
        try {
            channels.send(target.get(), row.subject(), row.body());
            finish(row.id(), "SENT", row.attempts() + 1, null);
        } catch (NotificationSender.SendFailure e) {
            retryOrFail(row, e.getMessage());
        } catch (RuntimeException e) {
            // The message text is generic on purpose. The underlying error may contain the bot token or URL.
            log.warn("Notification delivery failed unexpectedly for outbox row {}", row.id());
            retryOrFail(row, "Delivery failed unexpectedly.");
        }
    }

    private void retryOrFail(Row row, String reason) {
        int attempts = row.attempts() + 1;
        if (attempts >= MAX_ATTEMPTS) {
            finish(row.id(), "FAILED", attempts, reason);
            return;
        }
        Duration delay = BASE_BACKOFF.multipliedBy(1L << (attempts - 1));
        jdbc.sql("""
                        update notification_outbox set attempts = :attempts, last_error = :error, next_attempt_at = :next
                        where id = :id
                        """)
                .param("attempts", attempts)
                .param("error", truncate(reason, 300))
                .param("next", dev.r16a.pulse.common.db.Sql.ts(Instant.now().plus(delay)), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                .param("id", row.id())
                .update();
    }

    private void finish(long id, String status, int attempts, String error) {
        jdbc.sql("""
                        update notification_outbox
                        set status = :status, attempts = :attempts, last_error = :error,
                            sent_at = case when :status = 'SENT' then now() else null end
                        where id = :id
                        """)
                .param("status", status)
                .param("attempts", attempts)
                .param("error", truncate(error, 300))
                .param("id", id)
                .update();
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
