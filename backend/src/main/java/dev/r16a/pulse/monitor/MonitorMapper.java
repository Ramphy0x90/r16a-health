package dev.r16a.pulse.monitor;

import dev.r16a.pulse.check.CheckInput;
import dev.r16a.pulse.check.TlsInfo;
import dev.r16a.pulse.common.crypto.SecretBox;
import dev.r16a.pulse.monitor.MonitorSpecs.Assertions;
import dev.r16a.pulse.monitor.MonitorSpecs.HttpSpec;
import dev.r16a.pulse.monitor.MonitorSpecs.Secrets;
import dev.r16a.pulse.monitor.MonitorSpecs.StoredConfig;
import dev.r16a.pulse.monitor.MonitorViews.AssertionView;
import dev.r16a.pulse.monitor.MonitorViews.AuthView;
import dev.r16a.pulse.monitor.MonitorViews.CertificateView;
import dev.r16a.pulse.monitor.MonitorViews.HeartbeatView;
import dev.r16a.pulse.monitor.MonitorViews.HttpView;
import dev.r16a.pulse.monitor.MonitorViews.MonitorView;
import dev.r16a.pulse.monitor.MonitorViews.ScheduleView;
import dev.r16a.pulse.monitor.MonitorViews.TcpView;
import dev.r16a.pulse.monitor.MonitorViews.TlsAlertView;
import dev.r16a.pulse.monitor.MonitorViews.TlsView;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Converts between stored monitors and the shapes the API and the checkers use. Secret blobs are
 * sealed and opened here, so no other class has to know the AAD format.
 */
@Component
public class MonitorMapper {

    public static final String TOKEN_FIELD = "heartbeat_token";
    public static final String SECRETS_FIELD = "secrets";

    private final SecretBox box;
    private final ObjectMapper mapper;

    public MonitorMapper(SecretBox box, ObjectMapper mapper) {
        this.box = box;
        this.mapper = mapper;
    }

    public StoredConfig config(Monitor m) {
        try {
            return mapper.readValue(m.getConfig(), StoredConfig.class);
        } catch (RuntimeException e) {
            throw new IllegalStateException("Stored monitor configuration is unreadable for monitor " + m.getId());
        }
    }

    public String writeConfig(StoredConfig config) {
        return mapper.writeValueAsString(config);
    }

    public String sealSecrets(UUID monitorId, Secrets secrets) {
        return box.seal(mapper.writeValueAsString(secrets), aad(monitorId, SECRETS_FIELD));
    }

    public Secrets openSecrets(Monitor m) {
        if (m.getSecretsEnc() == null) {
            return new Secrets(null, List.of(), null);
        }
        return mapper.readValue(box.open(m.getSecretsEnc(), aad(m.getId(), SECRETS_FIELD)), Secrets.class);
    }

    public String sealToken(UUID monitorId, String token) {
        return box.seal(token, aad(monitorId, TOKEN_FIELD));
    }

    public String openToken(Monitor m) {
        return m.getHeartbeatTokenEnc() == null ? null : box.open(m.getHeartbeatTokenEnc(), aad(m.getId(), TOKEN_FIELD));
    }

    /** Builds the in-memory check input. Secrets are opened here and nowhere else. */
    public CheckInput checkInput(Monitor m) {
        StoredConfig config = config(m);
        HttpSpec http = config.http();
        if (m.getType() == Monitor.Type.HTTP || (m.getType() == Monitor.Type.HEARTBEAT && m.getHeartbeatMode() == Monitor.HeartbeatMode.PULL)) {
            return new CheckInput(m.getType(), m.getTimeoutMs(), http, null, null, openSecrets(m));
        }
        return new CheckInput(m.getType(), m.getTimeoutMs(), null,
                config.tcp(), config.tls(), null);
    }

    public MonitorView view(Monitor m, String folderPath, boolean includePushUrl, String publicUrl, Optional<Boolean> maintenance) {
        StoredConfig config = config(m);
        HttpSpec http = config.http();
        String pushUrl = null;
        if (includePushUrl && m.getHeartbeatMode() == Monitor.HeartbeatMode.PUSH) {
            String token = openToken(m);
            pushUrl = token == null ? null : publicUrl + "/api/v1/hb/" + token;
        }
        return new MonitorView(
                m.getId().toString(),
                m.getName(),
                m.getType(),
                m.getFolderId() == null ? null : m.getFolderId().toString(),
                folderPath,
                m.isPaused(),
                displayState(m, maintenance.orElse(false)),
                m.getStateSince(),
                new ScheduleView(m.getScheduleType().name(), m.getIntervalSeconds(), m.getCronExpression(), m.getCronZone()),
                m.getTimeoutMs(),
                m.getFailureThreshold(),
                m.getRecoveryThreshold(),
                m.isNotifyDegraded(),
                m.getRenotifyMinutes(),
                m.isInheritChannels(),
                m.getChannelIds().stream().map(UUID::toString).sorted().toList(),
                m.getTags().stream().sorted().toList(),
                http == null ? null : httpView(http, m),
                config.tcp() == null ? null : new TcpView(config.tcp().host(), config.tcp().port()),
                config.tls() == null ? null : new TlsView(config.tls().host(), config.tls().port(), config.tls().sni()),
                heartbeatView(m, pushUrl),
                new TlsAlertView(m.isTlsAlertsEnabled(), tlsDays(m.getTlsAlertDays())),
                certificate(m),
                m.getLastCheckedAt(),
                m.getLastLatencyMs(),
                m.getLastError(),
                m.getLastFailedAssertion(),
                m.getNextRunAt(),
                m.getCreatedAt(),
                m.getUpdatedAt());
    }

    /**
     * The state a visitor sees. Paused and maintenance override the stored state, because neither
     * one runs checks and neither should look like an outage.
     */
    public static String displayState(Monitor m, boolean inMaintenance) {
        if (m.isPaused()) {
            return "PAUSED";
        }
        if (inMaintenance) {
            return "MAINTENANCE";
        }
        return m.getState().name();
    }

    public static List<Integer> tlsDays(String csv) {
        if (csv == null || csv.isBlank()) {
            return List.of();
        }
        return Arrays.stream(csv.split(",")).map(String::trim).filter(s -> !s.isEmpty()).map(Integer::parseInt).sorted().toList();
    }

    static String joinDays(List<Integer> days) {
        return days.stream().distinct().sorted((a, b) -> b - a).map(String::valueOf).collect(Collectors.joining(","));
    }

    public static String aad(UUID monitorId, String field) {
        return "monitor:" + monitorId + ":" + field;
    }

    private HttpView httpView(HttpSpec http, Monitor m) {
        Secrets secrets = openSecretsSafely(m);
        Assertions a = http.assertions();
        AssertionView assertions = a == null ? null : new AssertionView(a.bodyContains(), a.bodyNotContains(),
                a.caseSensitive(), a.jsonPath(), a.jsonExpected(), a.headerName(), a.headerExpected(), a.headerMode(),
                a.maxResponseMs());
        return new HttpView(
                http.method(),
                http.url(),
                http.expectedStatus(),
                http.followRedirects(),
                http.maxRedirects(),
                http.bodyContentType(),
                secrets.body() != null && !secrets.body().isEmpty(),
                secrets.headers() == null ? 0 : secrets.headers().size(),
                new AuthView(http.authType(), http.authHeaderName(), http.authUsername(),
                        secrets.authSecret() != null && !secrets.authSecret().isEmpty()),
                assertions);
    }

    private Secrets openSecretsSafely(Monitor m) {
        try {
            return openSecrets(m);
        } catch (RuntimeException e) {
            return new Secrets(null, List.of(), null);
        }
    }

    private HeartbeatView heartbeatView(Monitor m, String pushUrl) {
        if (m.getType() != Monitor.Type.HEARTBEAT) {
            return null;
        }
        return new HeartbeatView(
                m.getHeartbeatMode() == null ? null : m.getHeartbeatMode().name(),
                m.getHeartbeatGraceSeconds(),
                pushUrl,
                m.getHeartbeatLastPingAt(),
                m.getHeartbeatLastStartAt(),
                m.getHeartbeatLastMessage());
    }

    private static CertificateView certificate(Monitor m) {
        if (m.getTlsExpiresAt() == null) {
            return null;
        }
        long days = Duration.between(Instant.now(), m.getTlsExpiresAt()).toDays();
        String fp = m.getTlsFingerprint();
        return new CertificateView(m.getTlsExpiresAt(), days, fp == null ? null : fp.substring(0, Math.min(16, fp.length())));
    }

    static TlsInfo tlsInfo(Monitor m) {
        return m.getTlsExpiresAt() == null ? null : new TlsInfo(m.getTlsExpiresAt(), m.getTlsFingerprint());
    }
}
