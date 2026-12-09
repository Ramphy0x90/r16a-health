package dev.r16a.pulse.dashboard;

import dev.r16a.pulse.common.config.PulseProperties;
import dev.r16a.pulse.common.error.ApiException;
import dev.r16a.pulse.folder.Folder;
import dev.r16a.pulse.folder.FolderRepository;
import dev.r16a.pulse.folder.FolderService;
import dev.r16a.pulse.maintenance.MaintenanceService;
import dev.r16a.pulse.monitor.Monitor;
import dev.r16a.pulse.monitor.MonitorMapper;
import dev.r16a.pulse.monitor.MonitorRepository;
import dev.r16a.pulse.monitor.MonitorViews.MonitorRow;
import dev.r16a.pulse.monitor.MonitorViews.MonitorView;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Read side of the dashboards. Uptime percentages read raw results for the recent part and hourly
 * rollups for anything older, joined at the first raw row, so an hour is never counted twice.
 */
@Service
public class DashboardService {

    static final Instant EPOCH_FAR_FUTURE = Instant.parse("9999-01-01T00:00:00Z");
    private static final Map<String, Integer> SEVERITY = Map.of(
            "DOWN", 5, "DEGRADED", 4, "MAINTENANCE", 3, "PENDING", 2, "UP", 1, "PAUSED", 0);

    public record Counts(int up, int down, int degraded, int pending, int paused, int maintenance) {
    }

    public record OpenIncident(String id, String monitorId, String monitorName, Instant openedAt, String cause) {
    }

    public record FolderGroup(String id, String name, String path, String status, List<MonitorRow> monitors) {
    }

    public record Overview(Counts counts, List<OpenIncident> incidents, List<FolderGroup> folders,
                           List<MonitorRow> unfiled) {
    }

    public record Uptime(Double h24, Double d7, Double d30) {
    }

    public record IncidentView(String id, String monitorId, String monitorName, Instant openedAt, Instant resolvedAt,
                               String cause, Long durationSeconds) {
    }

    public record CheckView(Instant checkedAt, String status, Integer statusCode, Integer latencyMs,
                            String failedAssertion, String error, String bodySnippet) {
    }

    public record MonitorDetail(MonitorView monitor, Uptime uptime, List<IncidentView> incidents, List<CheckView> checks) {
    }

    public record SeriesPoint(Instant t, Integer latencyMs, String status, Integer avgMs, Integer p95Ms, Integer maxMs,
                              Long failures, Long total) {
    }

    private final MonitorRepository monitors;
    private final FolderRepository folders;
    private final FolderService folderService;
    private final MaintenanceService maintenance;
    private final MonitorMapper mapper;
    private final JdbcClient jdbc;
    private final PulseProperties properties;

    public DashboardService(MonitorRepository monitors, FolderRepository folders, FolderService folderService,
                            MaintenanceService maintenance, MonitorMapper mapper, JdbcClient jdbc,
                            PulseProperties properties) {
        this.monitors = monitors;
        this.folders = folders;
        this.folderService = folderService;
        this.maintenance = maintenance;
        this.mapper = mapper;
        this.jdbc = jdbc;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public Overview overview(UUID userId, String query, String state, String type, String tag) {
        Instant now = Instant.now();
        List<Monitor> all = monitors.findByUserIdOrderByNameAsc(userId);
        Map<UUID, String> display = new HashMap<>();
        Map<UUID, MonitorRow> rowsById = new HashMap<>();
        Counts counts = new Counts(0, 0, 0, 0, 0, 0);
        for (Monitor m : all) {
            boolean inMaintenance = !m.isPaused() && maintenance.isActive(userId, m.getId(), m.getFolderId(), now);
            String shown = MonitorMapper.displayState(m, inMaintenance);
            display.put(m.getId(), shown);
            counts = bump(counts, shown);
        }
        for (Monitor m : all) {
            if (!matches(m, display.get(m.getId()), query, state, type, tag)) {
                continue;
            }
            rowsById.put(m.getId(), row(userId, m, display.get(m.getId()), now));
        }

        Map<UUID, Folder> folderById = new LinkedHashMap<>();
        for (Folder f : folders.findByUserIdOrderByPositionAscNameAsc(userId)) {
            folderById.put(f.getId(), f);
        }
        List<FolderGroup> groups = new ArrayList<>();
        for (Folder folder : folderById.values()) {
            List<MonitorRow> inFolder = new ArrayList<>();
            for (Monitor m : all) {
                if (folder.getId().equals(m.getFolderId()) && rowsById.containsKey(m.getId())) {
                    inFolder.add(rowsById.get(m.getId()));
                }
            }
            // A folder shows the worst state anywhere below it, so a down child is visible from the top.
            String worst = worstBelow(folder.getId(), folderById, all, display);
            groups.add(new FolderGroup(folder.getId().toString(), folder.getName(),
                    folderService.pathOf(userId, folder.getId()), worst, sortRows(inFolder)));
        }
        List<MonitorRow> unfiled = new ArrayList<>();
        for (Monitor m : all) {
            if (m.getFolderId() == null && rowsById.containsKey(m.getId())) {
                unfiled.add(rowsById.get(m.getId()));
            }
        }
        return new Overview(counts, openIncidents(userId), groups, sortRows(unfiled));
    }

    @Transactional(readOnly = true)
    public MonitorDetail detail(UUID userId, UUID id) {
        Monitor m = monitors.findByIdAndUserId(id, userId).orElseThrow(ApiException::notFound);
        Instant now = Instant.now();
        boolean inMaintenance = !m.isPaused() && maintenance.isActive(userId, id, m.getFolderId(), now);
        MonitorView view = mapper.view(m, folderService.pathOf(userId, m.getFolderId()), true,
                properties.publicUrl(), Optional.of(inMaintenance));
        Uptime uptime = new Uptime(
                uptime(id, now.minus(Duration.ofHours(24)), now),
                uptime(id, now.minus(Duration.ofDays(7)), now),
                uptime(id, now.minus(Duration.ofDays(30)), now));
        List<IncidentView> incidents = jdbc.sql("""
                        select id, opened_at, resolved_at, cause from incident
                        where monitor_id = :id and user_id = :user order by opened_at desc limit 20
                        """)
                .param("id", id)
                .param("user", userId)
                .query((rs, n) -> {
                    Instant opened = rs.getTimestamp("opened_at").toInstant();
                    Instant resolved = rs.getTimestamp("resolved_at") == null ? null : rs.getTimestamp("resolved_at").toInstant();
                    Long seconds = Duration.between(opened, resolved == null ? now : resolved).getSeconds();
                    return new IncidentView(rs.getString("id"), id.toString(), m.getName(), opened, resolved,
                            rs.getString("cause"), seconds);
                })
                .list();
        List<CheckView> checks = jdbc.sql("""
                        select checked_at, status, status_code, latency_ms, failed_assertion, error, body_snippet
                        from check_result where monitor_id = :id order by checked_at desc limit 50
                        """)
                .param("id", id)
                .query((rs, n) -> new CheckView(rs.getTimestamp("checked_at").toInstant(), rs.getString("status"),
                        (Integer) rs.getObject("status_code"), (Integer) rs.getObject("latency_ms"),
                        rs.getString("failed_assertion"), rs.getString("error"), rs.getString("body_snippet")))
                .list();
        return new MonitorDetail(view, uptime, incidents, checks);
    }

    /** Points for the response time chart. One hour and one day use raw results, longer ranges use hourly buckets. */
    @Transactional(readOnly = true)
    public List<SeriesPoint> series(UUID userId, UUID id, String range) {
        monitors.findByIdAndUserId(id, userId).orElseThrow(ApiException::notFound);
        Instant now = Instant.now();
        Duration span = switch (range == null ? "24h" : range.toLowerCase(Locale.ROOT)) {
            case "1h" -> Duration.ofHours(1);
            case "24h" -> Duration.ofHours(24);
            case "7d" -> Duration.ofDays(7);
            case "30d" -> Duration.ofDays(30);
            default -> throw ApiException.badRequest("The range must be 1h, 24h, 7d or 30d.");
        };
        Instant from = now.minus(span);
        if (span.compareTo(Duration.ofHours(24)) <= 0) {
            return jdbc.sql("""
                            select checked_at, latency_ms, status from check_result
                            where monitor_id = :id and checked_at >= :from order by checked_at limit 2000
                            """)
                    .param("id", id)
                    .param("from", dev.r16a.pulse.common.db.Sql.ts(from), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                    .query((rs, n) -> new SeriesPoint(rs.getTimestamp("checked_at").toInstant(),
                            (Integer) rs.getObject("latency_ms"), rs.getString("status"), null, null, null, null, null))
                    .list();
        }
        Instant rollupEnd = oldestRaw(id);
        List<SeriesPoint> out = new ArrayList<>();
        out.addAll(jdbc.sql("""
                        select bucket, avg_ms, p95_ms, max_ms, failures, total from check_rollup_hourly
                        where monitor_id = :id and bucket >= :from and bucket < :end order by bucket
                        """)
                .param("id", id)
                .param("from", dev.r16a.pulse.common.db.Sql.ts(from.truncatedTo(ChronoUnit.HOURS)), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                .param("end", dev.r16a.pulse.common.db.Sql.ts(rollupEnd), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                .query((rs, n) -> new SeriesPoint(rs.getTimestamp("bucket").toInstant(), null, null,
                        (Integer) rs.getObject("avg_ms"), (Integer) rs.getObject("p95_ms"),
                        (Integer) rs.getObject("max_ms"), rs.getLong("failures"), rs.getLong("total")))
                .list());
        out.addAll(jdbc.sql("""
                        select date_trunc('hour', checked_at) as bucket,
                               round(avg(latency_ms))::int as avg_ms,
                               round(percentile_cont(0.95) within group (order by latency_ms))::int as p95_ms,
                               max(latency_ms) as max_ms,
                               count(*) filter (where status = 'DOWN') as failures,
                               count(*) as total
                        from check_result
                        where monitor_id = :id and checked_at >= greatest(cast(:from as timestamptz), cast(:end as timestamptz))
                        group by 1 order by 1
                        """)
                .param("id", id)
                .param("from", dev.r16a.pulse.common.db.Sql.ts(from), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                .param("end", dev.r16a.pulse.common.db.Sql.ts(rollupEnd), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                .query((rs, n) -> new SeriesPoint(rs.getTimestamp("bucket").toInstant(), null, null,
                        (Integer) rs.getObject("avg_ms"), (Integer) rs.getObject("p95_ms"),
                        (Integer) rs.getObject("max_ms"), rs.getLong("failures"), rs.getLong("total")))
                .list());
        return out;
    }

    @Transactional(readOnly = true)
    public List<IncidentView> incidents(UUID userId, String state, UUID folderId, Instant from, Instant to) {
        String filter = state == null ? "ALL" : state.toUpperCase(Locale.ROOT);
        return jdbc.sql("""
                        select i.id, i.monitor_id, m.name, i.opened_at, i.resolved_at, i.cause
                        from incident i join monitor m on m.id = i.monitor_id
                        where i.user_id = :user
                          and (:filter = 'ALL' or (:filter = 'OPEN' and i.resolved_at is null)
                               or (:filter = 'RESOLVED' and i.resolved_at is not null))
                          and (cast(:folder as uuid) is null or m.folder_id = cast(:folder as uuid))
                          and (cast(:from as timestamptz) is null or i.opened_at >= cast(:from as timestamptz))
                          and (cast(:to as timestamptz) is null or i.opened_at < cast(:to as timestamptz))
                        order by i.opened_at desc limit 200
                        """)
                .param("user", userId)
                .param("filter", filter)
                .param("folder", folderId)
                .param("from", dev.r16a.pulse.common.db.Sql.ts(from), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                .param("to", dev.r16a.pulse.common.db.Sql.ts(to), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                .query((rs, n) -> {
                    Instant opened = rs.getTimestamp("opened_at").toInstant();
                    Instant resolved = rs.getTimestamp("resolved_at") == null ? null : rs.getTimestamp("resolved_at").toInstant();
                    return new IncidentView(rs.getString("id"), rs.getString("monitor_id"), rs.getString("name"), opened,
                            resolved, rs.getString("cause"),
                            Duration.between(opened, resolved == null ? Instant.now() : resolved).getSeconds());
                })
                .list();
    }

    private MonitorRow row(UUID userId, Monitor m, String shown, Instant now) {
        return new MonitorRow(
                m.getId().toString(),
                m.getName(),
                m.getType(),
                m.getFolderId() == null ? null : m.getFolderId().toString(),
                shown,
                m.getStateSince(),
                m.getLastLatencyMs(),
                m.getLastCheckedAt(),
                uptime(m.getId(), now.minus(Duration.ofHours(24)), now),
                uptime(m.getId(), now.minus(Duration.ofDays(7)), now),
                uptime(m.getId(), now.minus(Duration.ofDays(30)), now),
                m.getTlsExpiresAt() == null ? null : Duration.between(now, m.getTlsExpiresAt()).toDays(),
                latencies(m.getId()),
                hourlyStates(m.getId(), now),
                m.getTags().stream().sorted().toList());
    }

    /** Uptime percent over the window, or null when there were no checks. DEGRADED counts as up. */
    Double uptime(UUID monitorId, Instant from, Instant now) {
        Instant rollupEnd = oldestRaw(monitorId);
        long[] rolled = jdbc.sql("""
                        select coalesce(sum(total), 0), coalesce(sum(failures), 0) from check_rollup_hourly
                        where monitor_id = :id and bucket >= :from and bucket < :end
                        """)
                .param("id", monitorId)
                .param("from", dev.r16a.pulse.common.db.Sql.ts(from.truncatedTo(ChronoUnit.HOURS)), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                .param("end", dev.r16a.pulse.common.db.Sql.ts(rollupEnd), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                .query((rs, n) -> new long[]{rs.getLong(1), rs.getLong(2)})
                .single();
        long[] raw = jdbc.sql("""
                        select count(*), count(*) filter (where status = 'DOWN') from check_result
                        where monitor_id = :id and checked_at >= :from
                        """)
                .param("id", monitorId)
                .param("from", dev.r16a.pulse.common.db.Sql.ts(from), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                .query((rs, n) -> new long[]{rs.getLong(1), rs.getLong(2)})
                .single();
        long total = rolled[0] + raw[0];
        long failures = rolled[1] + raw[1];
        if (total == 0) {
            return null;
        }
        return Math.round((total - failures) * 10000.0 / total) / 100.0;
    }

    /** The first raw result of the monitor, which is where rollups must stop. Far future when there is none. */
    Instant oldestRaw(UUID monitorId) {
        Optional<Instant> oldest = jdbc.sql("select min(checked_at) from check_result where monitor_id = :id")
                .param("id", monitorId)
                .query((rs, n) -> rs.getTimestamp(1) == null ? null : rs.getTimestamp(1).toInstant())
                .optional()
                .flatMap(Optional::ofNullable);
        return oldest.map(t -> t.truncatedTo(ChronoUnit.HOURS)).orElse(EPOCH_FAR_FUTURE);
    }

    private List<Integer> latencies(UUID monitorId) {
        List<Integer> values = jdbc.sql("""
                        select latency_ms from check_result where monitor_id = :id and latency_ms is not null
                        order by checked_at desc limit 30
                        """)
                .param("id", monitorId)
                .query(Integer.class)
                .list();
        List<Integer> ordered = new ArrayList<>(values);
        java.util.Collections.reverse(ordered);
        return ordered;
    }

    /** Twenty four entries, oldest first, each "ISO hour|STATE". NODATA means no checks ran in that hour. */
    private List<String> hourlyStates(UUID monitorId, Instant now) {
        Instant start = now.truncatedTo(ChronoUnit.HOURS).minus(Duration.ofHours(23));
        Map<Instant, String> states = new HashMap<>();
        jdbc.sql("""
                        select date_trunc('hour', checked_at) as h,
                               count(*) filter (where status = 'DOWN') as down,
                               count(*) filter (where status = 'DEGRADED') as degraded,
                               count(*) as total
                        from check_result where monitor_id = :id and checked_at >= :from group by 1
                        """)
                .param("id", monitorId)
                .param("from", dev.r16a.pulse.common.db.Sql.ts(start), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                .query((rs, n) -> {
                    Instant h = rs.getTimestamp("h").toInstant();
                    String state = rs.getLong("down") > 0 ? "DOWN" : rs.getLong("degraded") > 0 ? "DEGRADED" : "UP";
                    states.put(h, state);
                    return null;
                })
                .list();
        List<String> out = new ArrayList<>();
        for (int i = 0; i < 24; i++) {
            Instant h = start.plus(Duration.ofHours(i));
            out.add(h + "|" + states.getOrDefault(h, "NODATA"));
        }
        return out;
    }

    private List<OpenIncident> openIncidents(UUID userId) {
        return jdbc.sql("""
                        select i.id, i.monitor_id, m.name, i.opened_at, i.cause
                        from incident i join monitor m on m.id = i.monitor_id
                        where i.user_id = :user and i.resolved_at is null order by i.opened_at desc
                        """)
                .param("user", userId)
                .query((rs, n) -> new OpenIncident(rs.getString("id"), rs.getString("monitor_id"), rs.getString("name"),
                        rs.getTimestamp("opened_at").toInstant(), rs.getString("cause")))
                .list();
    }

    private static boolean matches(Monitor m, String shown, String query, String state, String type, String tag) {
        if (query != null && !query.isBlank() && !m.getName().toLowerCase(Locale.ROOT).contains(query.trim().toLowerCase(Locale.ROOT))) {
            return false;
        }
        if (state != null && !state.isBlank() && !state.equalsIgnoreCase(shown)) {
            return false;
        }
        if (type != null && !type.isBlank() && !type.equalsIgnoreCase(m.getType().name())) {
            return false;
        }
        return tag == null || tag.isBlank() || m.getTags().contains(tag.trim().toLowerCase(Locale.ROOT));
    }

    private static Counts bump(Counts c, String shown) {
        return switch (shown) {
            case "UP" -> new Counts(c.up() + 1, c.down(), c.degraded(), c.pending(), c.paused(), c.maintenance());
            case "DOWN" -> new Counts(c.up(), c.down() + 1, c.degraded(), c.pending(), c.paused(), c.maintenance());
            case "DEGRADED" -> new Counts(c.up(), c.down(), c.degraded() + 1, c.pending(), c.paused(), c.maintenance());
            case "PENDING" -> new Counts(c.up(), c.down(), c.degraded(), c.pending() + 1, c.paused(), c.maintenance());
            case "PAUSED" -> new Counts(c.up(), c.down(), c.degraded(), c.pending(), c.paused() + 1, c.maintenance());
            default -> new Counts(c.up(), c.down(), c.degraded(), c.pending(), c.paused(), c.maintenance() + 1);
        };
    }

    private static String worstBelow(UUID folderId, Map<UUID, Folder> folderById, List<Monitor> all, Map<UUID, String> display) {
        String worst = "UP";
        for (Monitor m : all) {
            if (m.getFolderId() != null && isWithin(m.getFolderId(), folderId, folderById)) {
                String s = display.getOrDefault(m.getId(), "UP");
                if (SEVERITY.getOrDefault(s, 0) > SEVERITY.getOrDefault(worst, 0)) {
                    worst = s;
                }
            }
        }
        return worst;
    }

    private static boolean isWithin(UUID folderId, UUID ancestor, Map<UUID, Folder> folderById) {
        UUID current = folderId;
        int guard = 0;
        while (current != null && guard++ < 10) {
            if (current.equals(ancestor)) {
                return true;
            }
            Folder f = folderById.get(current);
            current = f == null ? null : f.getParentId();
        }
        return false;
    }

    private static List<MonitorRow> sortRows(List<MonitorRow> rows) {
        return rows.stream()
                .sorted(Comparator.comparing((MonitorRow r) -> -SEVERITY.getOrDefault(r.state(), 0))
                        .thenComparing(MonitorRow::name))
                .toList();
    }
}
