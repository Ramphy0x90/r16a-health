package dev.r16a.pulse.maintenance;

import dev.r16a.pulse.common.error.ApiException;
import dev.r16a.pulse.folder.FolderRepository;
import dev.r16a.pulse.monitor.MonitorRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Maintenance windows target one monitor or one folder. A folder window covers every monitor inside
 * it, including monitors in subfolders, so the check walks the folder chain with a recursive query.
 */
@Service
public class MaintenanceService {

    private static final Duration MAX_LENGTH = Duration.ofDays(31);

    public record WindowRequest(String name, Instant startsAt, Instant endsAt, UUID folderId, UUID monitorId) {
    }

    public record WindowView(String id, String name, Instant startsAt, Instant endsAt, String folderId, String monitorId,
                             boolean active) {
    }

    private final MaintenanceWindowRepository windows;
    private final FolderRepository folders;
    private final MonitorRepository monitors;
    private final JdbcClient jdbc;

    public MaintenanceService(MaintenanceWindowRepository windows, FolderRepository folders,
                              MonitorRepository monitors, JdbcClient jdbc) {
        this.windows = windows;
        this.folders = folders;
        this.monitors = monitors;
        this.jdbc = jdbc;
    }

    /** True when a window owned by the user covers this monitor now, directly or through a folder above it. */
    public boolean isActive(UUID userId, UUID monitorId, UUID folderId, Instant now) {
        return jdbc.sql("""
                        with recursive ancestors as (
                            select id, parent_id from folder where id = :folder
                            union all
                            select f.id, f.parent_id from folder f join ancestors a on f.id = a.parent_id
                        )
                        select exists (
                            select 1 from maintenance_window w
                            where w.user_id = :user and w.starts_at <= :now and w.ends_at > :now
                              and (w.monitor_id = :monitor or w.folder_id in (select id from ancestors))
                        )
                        """)
                .param("folder", folderId)
                .param("user", userId)
                .param("now", dev.r16a.pulse.common.db.Sql.ts(now), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                .param("monitor", monitorId)
                .query(Boolean.class)
                .single();
    }

    @Transactional(readOnly = true)
    public List<WindowView> list(UUID userId) {
        Instant now = Instant.now();
        return windows.findByUserIdOrderByStartsAtDesc(userId).stream()
                .map(w -> view(w, now))
                .toList();
    }

    @Transactional
    public WindowView create(UUID userId, WindowRequest req) {
        MaintenanceWindow w = new MaintenanceWindow(UUID.randomUUID(), userId);
        apply(userId, w, req);
        windows.saveAndFlush(w);
        return view(w, Instant.now());
    }

    @Transactional
    public WindowView update(UUID userId, UUID id, WindowRequest req) {
        MaintenanceWindow w = windows.findByIdAndUserId(id, userId).orElseThrow(ApiException::notFound);
        apply(userId, w, req);
        return view(w, Instant.now());
    }

    @Transactional
    public void delete(UUID userId, UUID id) {
        windows.delete(windows.findByIdAndUserId(id, userId).orElseThrow(ApiException::notFound));
    }

    private void apply(UUID userId, MaintenanceWindow w, WindowRequest req) {
        String name = req.name() == null ? "" : req.name().trim();
        if (name.isEmpty() || name.length() > 120) {
            throw ApiException.badRequest("Give the maintenance window a name of up to 120 characters.");
        }
        if (req.startsAt() == null || req.endsAt() == null || !req.endsAt().isAfter(req.startsAt())) {
            throw ApiException.badRequest("The window must end after it starts.");
        }
        if (Duration.between(req.startsAt(), req.endsAt()).compareTo(MAX_LENGTH) > 0) {
            throw ApiException.badRequest("A window can last at most 31 days.");
        }
        if ((req.folderId() == null) == (req.monitorId() == null)) {
            throw ApiException.badRequest("Choose one target: a folder or a monitor.");
        }
        if (req.folderId() != null && folders.findByIdAndUserId(req.folderId(), userId).isEmpty()) {
            throw ApiException.badRequest("The folder does not exist.");
        }
        if (req.monitorId() != null && monitors.findByIdAndUserId(req.monitorId(), userId).isEmpty()) {
            throw ApiException.badRequest("The monitor does not exist.");
        }
        w.setName(name);
        w.setStartsAt(req.startsAt());
        w.setEndsAt(req.endsAt());
        w.setFolderId(req.folderId());
        w.setMonitorId(req.monitorId());
    }

    private static WindowView view(MaintenanceWindow w, Instant now) {
        boolean active = !now.isBefore(w.getStartsAt()) && now.isBefore(w.getEndsAt());
        return new WindowView(w.getId().toString(), w.getName(), w.getStartsAt(), w.getEndsAt(),
                w.getFolderId() == null ? null : w.getFolderId().toString(),
                w.getMonitorId() == null ? null : w.getMonitorId().toString(), active);
    }
}
