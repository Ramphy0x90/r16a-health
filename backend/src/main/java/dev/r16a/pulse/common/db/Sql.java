package dev.r16a.pulse.common.db;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * Converts times for JdbcClient bindings. The PostgreSQL driver cannot infer a SQL type for an
 * Instant, and it rejects a java.sql.Timestamp declared as timestamptz. OffsetDateTime in UTC is
 * the form it accepts for timestamptz, so every time parameter goes through here.
 */
public final class Sql {

    private Sql() {
    }

    public static OffsetDateTime ts(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
