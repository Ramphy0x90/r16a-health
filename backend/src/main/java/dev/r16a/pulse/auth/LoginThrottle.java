package dev.r16a.pulse.auth;

import dev.r16a.pulse.common.error.ApiException;
import dev.r16a.pulse.monitor.MonitorService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Counts failed sign ins per account and per client address in PostgreSQL, so the limit holds
 * across replicas. A locked key rejects even the right password until the lock expires, which
 * keeps the account lock from being used to test guesses.
 */
@Component
public class LoginThrottle {

    static final Duration WINDOW = Duration.ofMinutes(15);
    static final Duration LOCK = Duration.ofMinutes(15);
    static final int ACCOUNT_LIMIT = 5;
    static final int ADDRESS_LIMIT = 30;

    private final JdbcClient jdbc;

    public LoginThrottle(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void assertNotLocked(String username, String address) {
        Instant now = Instant.now();
        if (isLocked(accountKey(username), now) || isLocked(addressKey(address), now)) {
            throw ApiException.tooManyRequests("Too many failed sign in attempts. Try again in a few minutes.");
        }
    }

    @Transactional
    public void recordFailure(String username, String address) {
        bump(accountKey(username), ACCOUNT_LIMIT);
        bump(addressKey(address), ADDRESS_LIMIT);
    }

    @Transactional
    public void clearAccount(String username) {
        jdbc.sql("delete from login_throttle where throttle_key = :key")
                .param("key", accountKey(username))
                .update();
    }

    private boolean isLocked(String key, Instant now) {
        Optional<Instant> lockedUntil = jdbc.sql("select locked_until from login_throttle where throttle_key = :key")
                .param("key", key)
                .query(Instant.class)
                .optional();
        return lockedUntil.map(until -> until.isAfter(now)).orElse(false);
    }

    private void bump(String key, int limit) {
        Instant now = Instant.now();
        Instant windowStart = now.minus(WINDOW);
        // Row lock so two concurrent failures cannot both read the same count and lose one.
        Optional<Row> existing = jdbc.sql("""
                        select failures, window_start from login_throttle where throttle_key = :key for update
                        """)
                .param("key", key)
                .query((rs, n) -> new Row(rs.getInt("failures"), rs.getTimestamp("window_start").toInstant()))
                .optional();
        if (existing.isEmpty()) {
            jdbc.sql("insert into login_throttle (throttle_key, failures, window_start) values (:key, 1, :now)")
                    .param("key", key)
                    .param("now", dev.r16a.pulse.common.db.Sql.ts(now), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                    .update();
            return;
        }
        Row row = existing.get();
        int failures = row.windowStart().isBefore(windowStart) ? 1 : row.failures() + 1;
        Instant start = row.windowStart().isBefore(windowStart) ? now : row.windowStart();
        Instant lockedUntil = failures >= limit ? now.plus(LOCK) : null;
        jdbc.sql("""
                        update login_throttle set failures = :failures, window_start = :start, locked_until = :locked
                        where throttle_key = :key
                        """)
                .param("failures", failures)
                .param("start", dev.r16a.pulse.common.db.Sql.ts(start), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                .param("locked", dev.r16a.pulse.common.db.Sql.ts(lockedUntil), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                .param("key", key)
                .update();
    }

    // Keys are hashed so the table never holds a plain username or client address. Usernames are
    // low entropy, so the hash does not hide them from someone who can guess names. The rows are
    // pruned a day after their window, which keeps the exposure short.
    static String accountKey(String username) {
        return "acct:" + MonitorService.sha256Hex(username.toLowerCase(java.util.Locale.ROOT));
    }

    static String addressKey(String address) {
        return "ip:" + MonitorService.sha256Hex(address);
    }

    private record Row(int failures, Instant windowStart) {
    }
}
