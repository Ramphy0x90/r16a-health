package dev.r16a.pulse.notification;

import dev.r16a.pulse.folder.FolderService;
import dev.r16a.pulse.monitor.Monitor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Writes one outbox row per effective channel. It runs inside the transaction that records the state
 * change, so an alert is queued if and only if the transition is stored.
 */
@Service
public class NotificationService {

    private final JdbcClient jdbc;
    private final FolderService folders;

    public NotificationService(JdbcClient jdbc, FolderService folders) {
        this.jdbc = jdbc;
        this.folders = folders;
    }

    @Transactional
    public void enqueue(Monitor monitor, String event, NotificationMessages.Message message, Instant now) {
        for (UUID channelId : effectiveChannels(monitor)) {
            jdbc.sql("""
                            insert into notification_outbox
                                (user_id, channel_id, monitor_id, event, subject, body_text, status, attempts, next_attempt_at, created_at)
                            values (:user, :channel, :monitor, :event, :subject, :body, 'PENDING', 0, :now, :now)
                            """)
                    .param("user", monitor.getUserId())
                    .param("channel", channelId)
                    .param("monitor", monitor.getId())
                    .param("event", event)
                    .param("subject", truncate(message.subject(), 300))
                    .param("body", message.text())
                    .param("now", dev.r16a.pulse.common.db.Sql.ts(now), java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                    .update();
        }
    }

    /** Monitor channels plus, when inherited, the channels of every folder above it. Disabled channels are dropped. */
    Set<UUID> effectiveChannels(Monitor monitor) {
        Set<UUID> candidates = new HashSet<>(monitor.getChannelIds());
        if (monitor.isInheritChannels() && monitor.getFolderId() != null) {
            candidates.addAll(folders.inheritedChannels(monitor.getUserId(), monitor.getFolderId()));
        }
        Set<UUID> out = new HashSet<>();
        for (UUID channelId : candidates) {
            boolean enabled = jdbc.sql("select enabled from notification_channel where id = :id and user_id = :user")
                    .param("id", channelId)
                    .param("user", monitor.getUserId())
                    .query(Boolean.class)
                    .optional()
                    .orElse(false);
            if (enabled) {
                out.add(channelId);
            }
        }
        return out;
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}
