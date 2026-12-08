package dev.r16a.pulse.incident;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "incident")
public class Incident {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "monitor_id", nullable = false)
    private UUID monitorId;

    @Column(name = "opened_at", nullable = false)
    private Instant openedAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(length = 500)
    private String cause;

    @Column(name = "last_notified_at")
    private Instant lastNotifiedAt;

    protected Incident() {
    }

    public Incident(UUID id, UUID userId, UUID monitorId, Instant openedAt, String cause) {
        this.id = id;
        this.userId = userId;
        this.monitorId = monitorId;
        this.openedAt = openedAt;
        this.cause = cause;
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public UUID getMonitorId() { return monitorId; }
    public Instant getOpenedAt() { return openedAt; }
    public Instant getResolvedAt() { return resolvedAt; }
    public void setResolvedAt(Instant resolvedAt) { this.resolvedAt = resolvedAt; }
    public String getCause() { return cause; }
    public void setCause(String cause) { this.cause = cause; }
    public Instant getLastNotifiedAt() { return lastNotifiedAt; }
    public void setLastNotifiedAt(Instant lastNotifiedAt) { this.lastNotifiedAt = lastNotifiedAt; }
}
