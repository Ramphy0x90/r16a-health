package dev.r16a.pulse.monitor;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "monitor")
public class Monitor {

    public enum Type { HTTP, TCP, TLS, HEARTBEAT }
    public enum State { PENDING, UP, DEGRADED, DOWN }
    public enum ScheduleType { INTERVAL, CRON }
    public enum HeartbeatMode { PUSH, PULL }

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "folder_id")
    private UUID folderId;

    @Column(nullable = false, length = 120)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Type type;

    @Column(nullable = false)
    private boolean paused;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private State state = State.PENDING;

    @Column(name = "inherit_channels", nullable = false)
    private boolean inheritChannels = true;

    @Column(name = "notify_degraded", nullable = false)
    private boolean notifyDegraded;

    @Column(name = "renotify_minutes")
    private Integer renotifyMinutes;

    @Enumerated(EnumType.STRING)
    @Column(name = "schedule_type", nullable = false, length = 16)
    private ScheduleType scheduleType;

    @Column(name = "interval_seconds")
    private Integer intervalSeconds;

    @Column(name = "cron_expression", length = 120)
    private String cronExpression;

    @Column(name = "cron_zone", length = 64)
    private String cronZone;

    @Column(name = "timeout_ms", nullable = false)
    private int timeoutMs = 10_000;

    @Column(name = "failure_threshold", nullable = false)
    private int failureThreshold = 2;

    @Column(name = "recovery_threshold", nullable = false)
    private int recoveryThreshold = 1;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private String config;

    @Column(name = "secrets_enc")
    private String secretsEnc;

    @Enumerated(EnumType.STRING)
    @Column(name = "heartbeat_mode", length = 8)
    private HeartbeatMode heartbeatMode;

    // The column is char(64) because every value is a fixed-length SHA-256 hex string. Schema
    // validation compares the JDBC type, so the mapping must say CHAR too.
    @Column(name = "heartbeat_token_hash", length = 64, unique = true)
    @JdbcTypeCode(SqlTypes.CHAR)
    private String heartbeatTokenHash;

    @Column(name = "heartbeat_token_enc")
    private String heartbeatTokenEnc;

    @Column(name = "heartbeat_grace_seconds")
    private Integer heartbeatGraceSeconds;

    @Column(name = "tls_alerts_enabled", nullable = false)
    private boolean tlsAlertsEnabled;

    @Column(name = "tls_alert_days", nullable = false, length = 64)
    private String tlsAlertDays = "30,14,7,1";

    @Column(name = "next_run_at", nullable = false)
    private Instant nextRunAt = Instant.now();

    @Column(name = "consecutive_failures", nullable = false)
    private int consecutiveFailures;

    @Column(name = "consecutive_successes", nullable = false)
    private int consecutiveSuccesses;

    @Column(name = "state_since")
    private Instant stateSince;

    @Column(name = "last_checked_at")
    private Instant lastCheckedAt;

    @Column(name = "last_latency_ms")
    private Integer lastLatencyMs;

    @Column(name = "last_error", length = 500)
    private String lastError;

    @Column(name = "last_failed_assertion", length = 120)
    private String lastFailedAssertion;

    @Column(name = "tls_expires_at")
    private Instant tlsExpiresAt;

    @Column(name = "tls_fingerprint", length = 64)
    @JdbcTypeCode(SqlTypes.CHAR)
    private String tlsFingerprint;

    @Column(name = "heartbeat_last_ping_at")
    private Instant heartbeatLastPingAt;

    @Column(name = "heartbeat_last_start_at")
    private Instant heartbeatLastStartAt;

    @Column(name = "heartbeat_last_message", length = 1024)
    private String heartbeatLastMessage;

    @Column(name = "last_notified_at")
    private Instant lastNotifiedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "monitor_tag", joinColumns = @JoinColumn(name = "monitor_id"))
    @Column(name = "tag", length = 40)
    private Set<String> tags = new HashSet<>();

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "monitor_channel", joinColumns = @JoinColumn(name = "monitor_id"))
    @Column(name = "channel_id")
    private Set<UUID> channelIds = new HashSet<>();

    protected Monitor() {
    }

    public Monitor(UUID id, UUID userId, Instant now) {
        this.id = id;
        this.userId = userId;
        this.createdAt = now;
        this.updatedAt = now;
        this.config = "{}";
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public UUID getFolderId() { return folderId; }
    public void setFolderId(UUID folderId) { this.folderId = folderId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public Type getType() { return type; }
    public void setType(Type type) { this.type = type; }
    public boolean isPaused() { return paused; }
    public void setPaused(boolean paused) { this.paused = paused; }
    public State getState() { return state; }
    public void setState(State state) { this.state = state; }
    public boolean isInheritChannels() { return inheritChannels; }
    public void setInheritChannels(boolean inheritChannels) { this.inheritChannels = inheritChannels; }
    public boolean isNotifyDegraded() { return notifyDegraded; }
    public void setNotifyDegraded(boolean notifyDegraded) { this.notifyDegraded = notifyDegraded; }
    public Integer getRenotifyMinutes() { return renotifyMinutes; }
    public void setRenotifyMinutes(Integer renotifyMinutes) { this.renotifyMinutes = renotifyMinutes; }
    public ScheduleType getScheduleType() { return scheduleType; }
    public void setScheduleType(ScheduleType scheduleType) { this.scheduleType = scheduleType; }
    public Integer getIntervalSeconds() { return intervalSeconds; }
    public void setIntervalSeconds(Integer intervalSeconds) { this.intervalSeconds = intervalSeconds; }
    public String getCronExpression() { return cronExpression; }
    public void setCronExpression(String cronExpression) { this.cronExpression = cronExpression; }
    public String getCronZone() { return cronZone; }
    public void setCronZone(String cronZone) { this.cronZone = cronZone; }
    public int getTimeoutMs() { return timeoutMs; }
    public void setTimeoutMs(int timeoutMs) { this.timeoutMs = timeoutMs; }
    public int getFailureThreshold() { return failureThreshold; }
    public void setFailureThreshold(int failureThreshold) { this.failureThreshold = failureThreshold; }
    public int getRecoveryThreshold() { return recoveryThreshold; }
    public void setRecoveryThreshold(int recoveryThreshold) { this.recoveryThreshold = recoveryThreshold; }
    public String getConfig() { return config; }
    public void setConfig(String config) { this.config = config; }
    public String getSecretsEnc() { return secretsEnc; }
    public void setSecretsEnc(String secretsEnc) { this.secretsEnc = secretsEnc; }
    public HeartbeatMode getHeartbeatMode() { return heartbeatMode; }
    public void setHeartbeatMode(HeartbeatMode heartbeatMode) { this.heartbeatMode = heartbeatMode; }
    public String getHeartbeatTokenHash() { return heartbeatTokenHash; }
    public void setHeartbeatTokenHash(String heartbeatTokenHash) { this.heartbeatTokenHash = heartbeatTokenHash; }
    public String getHeartbeatTokenEnc() { return heartbeatTokenEnc; }
    public void setHeartbeatTokenEnc(String heartbeatTokenEnc) { this.heartbeatTokenEnc = heartbeatTokenEnc; }
    public Integer getHeartbeatGraceSeconds() { return heartbeatGraceSeconds; }
    public void setHeartbeatGraceSeconds(Integer heartbeatGraceSeconds) { this.heartbeatGraceSeconds = heartbeatGraceSeconds; }
    public boolean isTlsAlertsEnabled() { return tlsAlertsEnabled; }
    public void setTlsAlertsEnabled(boolean tlsAlertsEnabled) { this.tlsAlertsEnabled = tlsAlertsEnabled; }
    public String getTlsAlertDays() { return tlsAlertDays; }
    public void setTlsAlertDays(String tlsAlertDays) { this.tlsAlertDays = tlsAlertDays; }
    public Instant getNextRunAt() { return nextRunAt; }
    public void setNextRunAt(Instant nextRunAt) { this.nextRunAt = nextRunAt; }
    public int getConsecutiveFailures() { return consecutiveFailures; }
    public void setConsecutiveFailures(int consecutiveFailures) { this.consecutiveFailures = consecutiveFailures; }
    public int getConsecutiveSuccesses() { return consecutiveSuccesses; }
    public void setConsecutiveSuccesses(int consecutiveSuccesses) { this.consecutiveSuccesses = consecutiveSuccesses; }
    public Instant getStateSince() { return stateSince; }
    public void setStateSince(Instant stateSince) { this.stateSince = stateSince; }
    public Instant getLastCheckedAt() { return lastCheckedAt; }
    public void setLastCheckedAt(Instant lastCheckedAt) { this.lastCheckedAt = lastCheckedAt; }
    public Integer getLastLatencyMs() { return lastLatencyMs; }
    public void setLastLatencyMs(Integer lastLatencyMs) { this.lastLatencyMs = lastLatencyMs; }
    public String getLastError() { return lastError; }
    public void setLastError(String lastError) { this.lastError = lastError; }
    public String getLastFailedAssertion() { return lastFailedAssertion; }
    public void setLastFailedAssertion(String lastFailedAssertion) { this.lastFailedAssertion = lastFailedAssertion; }
    public Instant getTlsExpiresAt() { return tlsExpiresAt; }
    public void setTlsExpiresAt(Instant tlsExpiresAt) { this.tlsExpiresAt = tlsExpiresAt; }
    public String getTlsFingerprint() { return tlsFingerprint; }
    public void setTlsFingerprint(String tlsFingerprint) { this.tlsFingerprint = tlsFingerprint; }
    public Instant getHeartbeatLastPingAt() { return heartbeatLastPingAt; }
    public void setHeartbeatLastPingAt(Instant v) { this.heartbeatLastPingAt = v; }
    public Instant getHeartbeatLastStartAt() { return heartbeatLastStartAt; }
    public void setHeartbeatLastStartAt(Instant v) { this.heartbeatLastStartAt = v; }
    public String getHeartbeatLastMessage() { return heartbeatLastMessage; }
    public void setHeartbeatLastMessage(String v) { this.heartbeatLastMessage = v; }
    public Instant getLastNotifiedAt() { return lastNotifiedAt; }
    public void setLastNotifiedAt(Instant lastNotifiedAt) { this.lastNotifiedAt = lastNotifiedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
    public Set<String> getTags() { return tags; }
    public void setTags(Set<String> tags) { this.tags = new HashSet<>(tags); }
    public Set<UUID> getChannelIds() { return channelIds; }
    public void setChannelIds(Set<UUID> channelIds) { this.channelIds = new HashSet<>(channelIds); }
}
