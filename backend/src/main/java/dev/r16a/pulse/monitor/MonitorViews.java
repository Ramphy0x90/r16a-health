package dev.r16a.pulse.monitor;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Request and response shapes for monitors. Requests carry secret fields that may be null, which
 * means keep the stored value on update. An empty string clears the value. Responses never carry a
 * stored secret. The heartbeat push URL is the one exception, and only the detail view returns it.
 */
public final class MonitorViews {

    private MonitorViews() {
    }

    public record MonitorRequest(
            @NotBlank @Size(max = 120) String name,
            @NotNull Monitor.Type type,
            UUID folderId,
            @NotNull @Valid ScheduleRequest schedule,
            @Min(500) @Max(60000) Integer timeoutMs,
            @Min(1) @Max(20) Integer failureThreshold,
            @Min(1) @Max(20) Integer recoveryThreshold,
            Boolean notifyDegraded,
            @Min(5) @Max(10080) Integer renotifyMinutes,
            Boolean inheritChannels,
            Set<UUID> channelIds,
            @Size(max = 10) Set<@Size(max = 40) String> tags,
            @Valid HttpRequest http,
            @Valid TcpRequest tcp,
            @Valid TlsRequest tls,
            @Valid HeartbeatRequest heartbeat,
            @Valid TlsAlertRequest tlsAlerts,
            Boolean rotateHeartbeatToken) {
    }

    public record ScheduleRequest(
            @NotBlank String type,
            Integer intervalSeconds,
            String cron,
            String zone) {
    }

    public record HttpRequest(
            String method,
            @Size(max = 2048) String url,
            @Size(max = 64) String expectedStatus,
            Boolean followRedirects,
            @Min(0) @Max(10) Integer maxRedirects,
            @Size(max = 100) String bodyContentType,
            /* null keeps the stored body, an empty string clears it. */
            @Size(max = 65536) String body,
            @Size(max = 10) List<@Valid HeaderRequest> headers,
            @Valid AuthRequest auth,
            @Valid AssertionRequest assertions) {
        @Override
        public String toString() {
            return "HttpRequest[method=" + method + ", url=" + url + ", body=[redacted], headers=[redacted]]";
        }
    }

    /** A null value keeps the stored value of the header with the same name. */
    public record HeaderRequest(@NotBlank @Size(max = 120) String name, @Size(max = 4096) String value) {
        @Override
        public String toString() {
            return "HeaderRequest[name=" + name + ", value=[redacted]]";
        }
    }

    public record AuthRequest(
            @NotBlank String type,
            @Size(max = 120) String headerName,
            @Size(max = 120) String username,
            @Size(max = 4096) String secret) {
        @Override
        public String toString() {
            return "AuthRequest[type=" + type + ", headerName=" + headerName + ", username=" + username + ", secret=[redacted]]";
        }
    }

    public record AssertionRequest(
            @Size(max = 500) String bodyContains,
            @Size(max = 500) String bodyNotContains,
            Boolean caseSensitive,
            @Size(max = 255) String jsonPath,
            @Size(max = 500) String jsonExpected,
            @Size(max = 120) String headerName,
            @Size(max = 500) String headerExpected,
            String headerMode,
            @Min(1) @Max(600000) Integer maxResponseMs) {
    }

    public record TcpRequest(@NotBlank @Size(max = 255) String host, @Min(1) @Max(65535) Integer port) {
    }

    public record TlsRequest(@NotBlank @Size(max = 255) String host, @Min(1) @Max(65535) Integer port,
                             @Size(max = 255) String sni) {
    }

    public record HeartbeatRequest(String mode, @Min(60) @Max(86400) Integer graceSeconds) {
    }

    public record TlsAlertRequest(boolean enabled, List<@Min(1) @Max(365) Integer> days) {
    }

    public record ScheduleView(String type, Integer intervalSeconds, String cron, String zone) {
    }

    public record AuthView(String type, String headerName, String username, boolean hasSecret) {
    }

    public record AssertionView(String bodyContains, String bodyNotContains, boolean caseSensitive, String jsonPath,
                                String jsonExpected, String headerName, String headerExpected, String headerMode,
                                Integer maxResponseMs) {
    }

    public record HttpView(String method, String url, String expectedStatus, boolean followRedirects, int maxRedirects,
                           String bodyContentType, boolean hasBody, int headerCount, AuthView auth,
                           AssertionView assertions) {
    }

    public record TcpView(String host, int port) {
    }

    public record TlsView(String host, int port, String sni) {
    }

    public record HeartbeatView(String mode, Integer graceSeconds, String pushUrl, Instant lastPingAt,
                                Instant lastStartAt, String lastMessage) {
    }

    public record TlsAlertView(boolean enabled, List<Integer> days) {
    }

    public record CertificateView(Instant expiresAt, Long daysLeft, String fingerprint) {
    }

    /** Full monitor detail. The push URL appears here only. */
    public record MonitorView(
            String id,
            String name,
            Monitor.Type type,
            String folderId,
            String folderPath,
            boolean paused,
            String state,
            Instant stateSince,
            ScheduleView schedule,
            int timeoutMs,
            int failureThreshold,
            int recoveryThreshold,
            boolean notifyDegraded,
            Integer renotifyMinutes,
            boolean inheritChannels,
            List<String> channelIds,
            List<String> tags,
            HttpView http,
            TcpView tcp,
            TlsView tls,
            HeartbeatView heartbeat,
            TlsAlertView tlsAlerts,
            CertificateView certificate,
            Instant lastCheckedAt,
            Integer lastLatencyMs,
            String lastError,
            String lastFailedAssertion,
            Instant nextRunAt,
            Instant createdAt,
            Instant updatedAt) {
    }

    /** A row on the overview. Uptime is a percentage with two decimals, or null when there is no data. */
    public record MonitorRow(
            String id,
            String name,
            Monitor.Type type,
            String folderId,
            String state,
            Instant stateSince,
            Integer lastLatencyMs,
            Instant lastCheckedAt,
            Double uptime24h,
            Double uptime7d,
            Double uptime30d,
            Long tlsDaysLeft,
            List<Integer> latencySeries,
            List<String> hourlyStates,
            List<String> tags) {
    }
}
