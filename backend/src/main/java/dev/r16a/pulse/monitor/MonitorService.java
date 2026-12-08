package dev.r16a.pulse.monitor;

import dev.r16a.pulse.check.CheckOutcome;
import dev.r16a.pulse.check.CheckRunner;
import dev.r16a.pulse.check.HttpChecker;
import dev.r16a.pulse.check.JsonPaths;
import dev.r16a.pulse.check.StatusRanges;
import dev.r16a.pulse.common.config.PulseProperties;
import dev.r16a.pulse.common.error.ApiException;
import dev.r16a.pulse.folder.Folder;
import dev.r16a.pulse.folder.FolderRepository;
import dev.r16a.pulse.folder.FolderService;
import dev.r16a.pulse.monitor.MonitorSpecs.Assertions;
import dev.r16a.pulse.monitor.MonitorSpecs.Header;
import dev.r16a.pulse.monitor.MonitorSpecs.HttpSpec;
import dev.r16a.pulse.monitor.MonitorSpecs.Secrets;
import dev.r16a.pulse.monitor.MonitorSpecs.StoredConfig;
import dev.r16a.pulse.monitor.MonitorSpecs.TcpSpec;
import dev.r16a.pulse.monitor.MonitorSpecs.TlsSpec;
import dev.r16a.pulse.monitor.MonitorViews.AssertionRequest;
import dev.r16a.pulse.monitor.MonitorViews.AuthRequest;
import dev.r16a.pulse.monitor.MonitorViews.HeaderRequest;
import dev.r16a.pulse.monitor.MonitorViews.HeartbeatRequest;
import dev.r16a.pulse.monitor.MonitorViews.HttpRequest;
import dev.r16a.pulse.monitor.MonitorViews.MonitorRequest;
import dev.r16a.pulse.monitor.MonitorViews.ScheduleRequest;
import dev.r16a.pulse.monitor.MonitorViews.TcpRequest;
import dev.r16a.pulse.monitor.MonitorViews.TlsAlertRequest;
import dev.r16a.pulse.monitor.MonitorViews.TlsRequest;
import dev.r16a.pulse.notification.ChannelRepository;
import dev.r16a.pulse.schedule.CheckRecorder;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Monitor rules and CRUD. Validation is done here, once, for every entry point. The create and edit
 * forms, the unsaved test, and the heartbeat token rotation. The checkers trust what this class has
 * already accepted.
 */
@Service
public class MonitorService {

    static final String DEFAULT_STATUS = "200-299";
    private static final Pattern HOSTNAME = Pattern.compile(
            "^(?=.{1,253}$)([A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?\\.)*[A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?$");
    private static final Pattern IP_LITERAL = Pattern.compile("^[0-9A-Fa-f:.]{2,45}$");
    private static final Pattern TAG = Pattern.compile("[a-z0-9][a-z0-9_.-]{0,39}");
    private static final Pattern HEADER_NAME = Pattern.compile("[!#$%&'*+.^_`|~0-9A-Za-z-]{1,120}");
    private static final Set<String> METHODS = Set.of("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS");
    private static final Set<String> AUTH_TYPES = Set.of("NONE", "BEARER", "API_KEY", "BASIC");
    private static final Set<String> FORBIDDEN_HEADERS = Set.of("host", "content-length", "transfer-encoding", "connection", "upgrade");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final MonitorRepository monitors;
    private final FolderRepository folders;
    private final FolderService folderService;
    private final ChannelRepository channels;
    private final MonitorMapper mapper;
    private final PulseProperties properties;
    private final CheckRunner runner;
    private final CheckRecorder recorder;

    public MonitorService(MonitorRepository monitors, FolderRepository folders, FolderService folderService,
                          ChannelRepository channels, MonitorMapper mapper, PulseProperties properties,
                          CheckRunner runner, CheckRecorder recorder) {
        this.monitors = monitors;
        this.folders = folders;
        this.folderService = folderService;
        this.channels = channels;
        this.mapper = mapper;
        this.properties = properties;
        this.runner = runner;
        this.recorder = recorder;
    }

    @Transactional(readOnly = true)
    public MonitorViews.MonitorView get(UUID userId, UUID id) {
        Monitor m = owned(userId, id);
        return mapper.view(m, folderService.pathOf(userId, m.getFolderId()), true, properties.publicUrl(), Optional.empty());
    }

    @Transactional
    public MonitorViews.MonitorView create(UUID userId, MonitorRequest req) {
        Instant now = Instant.now();
        Monitor m = new Monitor(UUID.randomUUID(), userId, now);
        apply(userId, m, req, null, now);
        if (m.getFolderId() != null && folderPaused(userId, m.getFolderId())) {
            m.setPaused(true);
        }
        monitors.saveAndFlush(m);
        return mapper.view(m, folderService.pathOf(userId, m.getFolderId()), true, properties.publicUrl(), Optional.empty());
    }

    @Transactional
    public MonitorViews.MonitorView update(UUID userId, UUID id, MonitorRequest req) {
        Monitor m = owned(userId, id);
        Instant now = Instant.now();
        apply(userId, m, req, m, now);
        return mapper.view(m, folderService.pathOf(userId, m.getFolderId()), true, properties.publicUrl(), Optional.empty());
    }

    @Transactional
    public MonitorViews.MonitorView duplicate(UUID userId, UUID id) {
        Monitor source = owned(userId, id);
        Instant now = Instant.now();
        Monitor copy = new Monitor(UUID.randomUUID(), userId, now);
        copy.setName(truncate(source.getName() + " (copy)", 120));
        copy.setFolderId(source.getFolderId());
        copy.setType(source.getType());
        copy.setScheduleType(source.getScheduleType());
        copy.setIntervalSeconds(source.getIntervalSeconds());
        copy.setCronExpression(source.getCronExpression());
        copy.setCronZone(source.getCronZone());
        copy.setTimeoutMs(source.getTimeoutMs());
        copy.setFailureThreshold(source.getFailureThreshold());
        copy.setRecoveryThreshold(source.getRecoveryThreshold());
        copy.setNotifyDegraded(source.isNotifyDegraded());
        copy.setRenotifyMinutes(source.getRenotifyMinutes());
        copy.setInheritChannels(source.isInheritChannels());
        copy.setChannelIds(source.getChannelIds());
        copy.setTags(source.getTags());
        copy.setConfig(source.getConfig());
        copy.setTlsAlertsEnabled(source.isTlsAlertsEnabled());
        copy.setTlsAlertDays(source.getTlsAlertDays());
        copy.setHeartbeatMode(source.getHeartbeatMode());
        copy.setHeartbeatGraceSeconds(source.getHeartbeatGraceSeconds());
        if (source.getSecretsEnc() != null) {
            // Secrets are sealed with the row id in their associated data, so they are reopened and sealed again.
            copy.setSecretsEnc(mapper.sealSecrets(copy.getId(), mapper.openSecrets(source)));
        }
        if (source.getType() == Monitor.Type.HEARTBEAT && source.getHeartbeatMode() == Monitor.HeartbeatMode.PUSH) {
            assignNewToken(copy, now);
        }
        copy.setPaused(source.isPaused());
        copy.setNextRunAt(now);
        monitors.saveAndFlush(copy);
        return mapper.view(copy, folderService.pathOf(userId, copy.getFolderId()), true, properties.publicUrl(), Optional.empty());
    }

    @Transactional
    public void delete(UUID userId, UUID id) {
        monitors.delete(owned(userId, id));
    }

    @Transactional
    public MonitorViews.MonitorView setPaused(UUID userId, UUID id, boolean paused) {
        Monitor m = owned(userId, id);
        m.setPaused(paused);
        if (!paused) {
            m.setNextRunAt(Instant.now());
        }
        m.setUpdatedAt(Instant.now());
        return mapper.view(m, folderService.pathOf(userId, m.getFolderId()), true, properties.publicUrl(), Optional.empty());
    }

    /** The next five run times for a proposed schedule, so the form can show them before saving. */
    public List<Instant> previewSchedule(MonitorViews.ScheduleRequest req) {
        if (req == null || req.type() == null) {
            throw ApiException.badRequest("Choose INTERVAL or CRON.");
        }
        List<Instant> out = new ArrayList<>();
        Instant from = Instant.now();
        if ("CRON".equalsIgnoreCase(req.type())) {
            if (req.cron() == null || req.zone() == null) {
                throw ApiException.badRequest("A cron schedule needs an expression and a time zone.");
            }
            for (int i = 0; i < 5; i++) {
                from = dev.r16a.pulse.monitor.Schedules.nextCron(req.cron(), req.zone(), from);
                out.add(from);
            }
        } else {
            if (req.intervalSeconds() == null) {
                throw ApiException.badRequest("An interval schedule needs intervalSeconds.");
            }
            for (int i = 0; i < 5; i++) {
                from = Schedules.nextInterval(req.intervalSeconds(), from, false);
                out.add(from);
            }
        }
        return out;
    }

    /** Runs one check now and records it like a scheduled check. Paused monitors must be resumed first. */
    /** Not transactional. The check can take seconds, and no database connection should wait on it. */
    public CheckOutcome checkNow(UUID userId, UUID id) {
        Monitor m = owned(userId, id);
        if (m.isPaused()) {
            throw new ApiException(HttpStatus.CONFLICT, "Resume the monitor before checking it.");
        }
        if (m.getType() == Monitor.Type.HEARTBEAT && m.getHeartbeatMode() == Monitor.HeartbeatMode.PUSH) {
            throw ApiException.badRequest("A push heartbeat is checked by the job that calls its URL.");
        }
        CheckOutcome outcome = runner.runWithDeadline(mapper.checkInput(m));
        recorder.record(m.getId(), outcome, Instant.now(), true);
        return outcome;
    }

    /**
     * Runs the form's configuration once without saving it. Nothing is written, and the result
     * includes the failing assertion. A monitorId lets an edit reuse its stored secrets.
     */
    public CheckOutcome testUnsaved(UUID userId, UUID monitorId, MonitorRequest req) {
        Monitor draft = new Monitor(UUID.randomUUID(), userId, Instant.now());
        Monitor existing = monitorId == null ? null : owned(userId, monitorId);
        apply(userId, draft, req, existing, Instant.now());
        return runner.runWithDeadline(mapper.checkInput(draft));
    }

    @Transactional
    public MonitorViews.MonitorView rotateHeartbeatToken(UUID userId, UUID id) {
        Monitor m = owned(userId, id);
        if (m.getType() != Monitor.Type.HEARTBEAT || m.getHeartbeatMode() != Monitor.HeartbeatMode.PUSH) {
            throw ApiException.badRequest("Only push heartbeats have a token.");
        }
        assignNewToken(m, Instant.now());
        return mapper.view(m, folderService.pathOf(userId, m.getFolderId()), true, properties.publicUrl(), Optional.empty());
    }

    /** Validates the request and writes every field onto the monitor. Secrets are kept or replaced per field. */
    void apply(UUID userId, Monitor m, MonitorRequest req, Monitor existing, Instant now) {
        String beforeSchedule = scheduleKey(m);
        boolean typeChanged = existing != null && existing.getType() != req.type();
        StoredConfig previous = existing == null ? null : mapper.config(existing);
        Secrets previousSecrets = existing == null ? null : mapper.openSecrets(existing);
        if (typeChanged) {
            previous = null;
            previousSecrets = null;
        }

        String name = req.name() == null ? "" : req.name().trim();
        if (name.isEmpty()) {
            throw ApiException.badRequest("Give the monitor a name.");
        }
        m.setName(name);
        m.setType(req.type());
        if (req.folderId() != null) {
            folders.findByIdAndUserId(req.folderId(), userId).orElseThrow(() -> ApiException.badRequest("The folder does not exist."));
        }
        m.setFolderId(req.folderId());
        m.setTimeoutMs(req.timeoutMs() == null ? 10_000 : req.timeoutMs());
        m.setNotifyDegraded(Boolean.TRUE.equals(req.notifyDegraded()));
        m.setRenotifyMinutes(req.renotifyMinutes());
        m.setInheritChannels(req.inheritChannels() == null || req.inheritChannels());
        m.setChannelIds(validChannels(userId, req.channelIds()));
        m.setTags(validTags(req.tags()));
        applySchedule(m, req.schedule(), now);
        applyThresholds(m, req);

        StoredConfig config;
        Secrets secrets = null;
        switch (req.type()) {
            case HTTP -> {
                HttpSpec http = httpSpec(req.http(), previous == null ? null : previous.http(), true);
                config = new StoredConfig(http, null, null);
                secrets = httpSecrets(req.http(), previousSecrets, previous == null ? null : previous.http());
                applyTlsAlerts(m, req.tlsAlerts());
            }
            case TCP -> {
                TcpRequest tcp = req.tcp();
                if (tcp == null) {
                    throw ApiException.badRequest("Enter the host and port to check.");
                }
                String host = validHost(tcp.host());
                config = new StoredConfig(null, new TcpSpec(host, port(tcp.port(), 1)), null);
                m.setTlsAlertsEnabled(false);
            }
            case TLS -> {
                TlsRequest tls = req.tls();
                if (tls == null) {
                    throw ApiException.badRequest("Enter the host to check the certificate of.");
                }
                String sni = tls.sni() == null || tls.sni().isBlank() ? null : validHost(tls.sni());
                config = new StoredConfig(null, null, new TlsSpec(validHost(tls.host()), port(tls.port(), 443), sni));
                m.setTlsAlertsEnabled(true);
                m.setTlsAlertDays(joinDays(validDays(req.tlsAlerts() == null ? null : req.tlsAlerts().days(), true)));
            }
            case HEARTBEAT -> {
                applyHeartbeat(m, req.heartbeat(), now);
                if (m.getHeartbeatMode() == Monitor.HeartbeatMode.PULL) {
                    HttpSpec http = httpSpec(req.http(), previous == null ? null : previous.http(), true);
                    config = new StoredConfig(http, null, null);
                    secrets = httpSecrets(req.http(), previousSecrets, previous == null ? null : previous.http());
                    applyTlsAlerts(m, req.tlsAlerts());
                } else {
                    config = new StoredConfig(null, null, null);
                    m.setTlsAlertsEnabled(false);
                }
            }
            default -> throw ApiException.badRequest("That monitor type is not supported.");
        }
        m.setConfig(mapper.writeConfig(config));
        m.setSecretsEnc(secrets == null ? null : mapper.sealSecrets(m.getId(), secrets));

        if (req.type() == Monitor.Type.HEARTBEAT && m.getHeartbeatMode() == Monitor.HeartbeatMode.PUSH) {
            if (m.getHeartbeatTokenHash() == null || Boolean.TRUE.equals(req.rotateHeartbeatToken())) {
                assignNewToken(m, now);
            }
        } else {
            m.setHeartbeatTokenHash(null);
            m.setHeartbeatTokenEnc(null);
        }
        // Editing a monitor keeps its place in the schedule unless the schedule itself changed.
        if (existing == null || typeChanged || !scheduleKey(m).equals(beforeSchedule)) {
            m.setNextRunAt(initialRun(m, now));
        }
        m.setUpdatedAt(now);
    }

    private static String scheduleKey(Monitor m) {
        return String.join("|", String.valueOf(m.getType()), String.valueOf(m.getScheduleType()),
                String.valueOf(m.getIntervalSeconds()), String.valueOf(m.getCronExpression()),
                String.valueOf(m.getCronZone()), String.valueOf(m.getHeartbeatMode()),
                String.valueOf(m.getHeartbeatGraceSeconds()));
    }

    private void applySchedule(Monitor m, ScheduleRequest s, Instant now) {
        if (s == null || s.type() == null) {
            throw ApiException.badRequest("Choose a schedule.");
        }
        switch (s.type().toUpperCase(Locale.ROOT)) {
            case "INTERVAL" -> {
                Integer interval = s.intervalSeconds();
                if (interval == null || interval < properties.minIntervalSeconds() || interval > 86_400) {
                    throw ApiException.badRequest("The interval must be between "
                            + properties.minIntervalSeconds() + " seconds and 24 hours.");
                }
                m.setScheduleType(Monitor.ScheduleType.INTERVAL);
                m.setIntervalSeconds(interval);
                m.setCronExpression(null);
                m.setCronZone(null);
            }
            case "CRON" -> {
                String expression = s.cron() == null ? "" : s.cron().trim();
                String zone = s.zone() == null || s.zone().isBlank() ? "UTC" : s.zone().trim();
                try {
                    Schedules.parse(expression);
                    Schedules.zone(zone);
                } catch (IllegalArgumentException e) {
                    throw ApiException.badRequest(e.getMessage());
                }
                m.setScheduleType(Monitor.ScheduleType.CRON);
                m.setIntervalSeconds(null);
                m.setCronExpression(expression);
                m.setCronZone(zone);
            }
            default -> throw ApiException.badRequest("The schedule type must be INTERVAL or CRON.");
        }
    }

    private void applyThresholds(Monitor m, MonitorRequest req) {
        m.setFailureThreshold(req.failureThreshold() == null ? 2 : req.failureThreshold());
        m.setRecoveryThreshold(req.recoveryThreshold() == null ? 1 : req.recoveryThreshold());
        if (m.getType() == Monitor.Type.HEARTBEAT && m.getHeartbeatMode() == Monitor.HeartbeatMode.PUSH) {
            // A missed ping is a failure on its own, so the threshold does not apply to push heartbeats.
            m.setFailureThreshold(1);
        }
    }

    private void applyHeartbeat(Monitor m, HeartbeatRequest hb, Instant now) {
        Monitor.HeartbeatMode mode = Monitor.HeartbeatMode.PUSH;
        if (hb != null && hb.mode() != null) {
            try {
                mode = Monitor.HeartbeatMode.valueOf(hb.mode().trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw ApiException.badRequest("The heartbeat mode must be PUSH or PULL.");
            }
        }
        m.setHeartbeatMode(mode);
        int grace = hb == null || hb.graceSeconds() == null ? 300 : hb.graceSeconds();
        if (grace < 60 || grace > 86_400) {
            throw ApiException.badRequest("The grace period must be between 1 minute and 24 hours.");
        }
        m.setHeartbeatGraceSeconds(grace);
    }

    private void applyTlsAlerts(Monitor m, TlsAlertRequest alerts) {
        boolean enabled = alerts != null && alerts.enabled();
        m.setTlsAlertsEnabled(enabled);
        if (enabled) {
            m.setTlsAlertDays(joinDays(validDays(alerts.days(), true)));
        }
    }

    private HttpSpec httpSpec(HttpRequest req, HttpSpec previous, boolean required) {
        if (req == null) {
            throw ApiException.badRequest("Enter the request details for the HTTP check.");
        }
        String method = req.method() == null ? "GET" : req.method().trim().toUpperCase(Locale.ROOT);
        if (!METHODS.contains(method)) {
            throw ApiException.badRequest("The method must be one of GET, HEAD, POST, PUT, PATCH, DELETE or OPTIONS.");
        }
        String url = req.url() == null ? "" : req.url().trim();
        try {
            HttpChecker.validateUrl(url);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest(e.getMessage());
        }
        String expected = req.expectedStatus() == null || req.expectedStatus().isBlank() ? DEFAULT_STATUS : req.expectedStatus().trim();
        try {
            StatusRanges.parse(expected);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest(e.getMessage());
        }
        AuthRequest auth = req.auth();
        String authType = auth == null || auth.type() == null ? "NONE" : auth.type().trim().toUpperCase(Locale.ROOT);
        if (!AUTH_TYPES.contains(authType)) {
            throw ApiException.badRequest("The authentication type must be NONE, BEARER, API_KEY or BASIC.");
        }
        String headerName = null;
        String username = null;
        if ("API_KEY".equals(authType)) {
            headerName = auth.headerName() == null ? "" : auth.headerName().trim();
            if (!HEADER_NAME.matcher(headerName).matches()) {
                throw ApiException.badRequest("Enter the header name that carries the API key, for example X-API-Key.");
            }
        }
        if ("BASIC".equals(authType)) {
            username = auth.username() == null ? "" : auth.username().trim();
            if (username.isEmpty()) {
                throw ApiException.badRequest("Enter the username for basic authentication.");
            }
        }
        Assertions assertions = assertions(req.assertions());
        int maxRedirects = req.maxRedirects() == null ? 5 : req.maxRedirects();
        String contentType = req.bodyContentType() == null || req.bodyContentType().isBlank() ? "application/json" : req.bodyContentType().trim();
        return new HttpSpec(method, url, expected,
                Boolean.TRUE.equals(req.followRedirects()), maxRedirects, contentType,
                authType, headerName, username, assertions);
    }

    private Assertions assertions(AssertionRequest a) {
        if (a == null) {
            return new Assertions(null, null, true, null, null, null, null, "EQUALS", null);
        }
        String mode = a.headerMode() == null ? "EQUALS" : a.headerMode().trim().toUpperCase(Locale.ROOT);
        if (!mode.equals("EQUALS") && !mode.equals("CONTAINS")) {
            throw ApiException.badRequest("The header match must be EQUALS or CONTAINS.");
        }
        if (a.jsonPath() != null && !a.jsonPath().isBlank()) {
            try {
                JsonPaths.validate(a.jsonPath().trim());
            } catch (IllegalArgumentException e) {
                throw ApiException.badRequest(e.getMessage());
            }
        }
        return new Assertions(
                emptyToNull(a.bodyContains()),
                emptyToNull(a.bodyNotContains()),
                a.caseSensitive() == null || a.caseSensitive(),
                emptyToNull(a.jsonPath() == null ? null : a.jsonPath().trim()),
                a.jsonExpected(),
                emptyToNull(a.headerName() == null ? null : a.headerName().trim()),
                a.headerExpected(),
                mode,
                a.maxResponseMs());
    }

    /**
     * Builds the secret blob. A null body, header value or auth secret keeps the stored one, but only
     * when the auth type did not change, because a token is never valid as a different credential.
     */
    private Secrets httpSecrets(HttpRequest req, Secrets previous, HttpSpec previousSpec) {
        // Stored credentials, headers and body belong to the old origin. A changed origin must
        // supply them again, so a URL edit cannot send the old token to a new host.
        boolean sameOrigin = previousSpec != null && HttpChecker.sameOriginText(previousSpec.url(), req.url());
        Secrets prev = previous == null || !sameOrigin ? new Secrets(null, List.of(), null) : previous;
        String body = req.body() == null ? prev.body() : (req.body().isEmpty() ? null : req.body());
        List<Header> headers = headersFor(req.headers(), prev.headers());
        AuthRequest auth = req.auth();
        String authType = auth == null || auth.type() == null ? "NONE" : auth.type().trim().toUpperCase(Locale.ROOT);
        String authSecret;
        if ("NONE".equals(authType)) {
            authSecret = null;
        } else if (auth.secret() == null) {
            boolean sameType = previousSpec != null && authType.equals(previousSpec.authType());
            if (!sameType || prev.authSecret() == null) {
                throw ApiException.badRequest("Enter the secret for the selected authentication.");
            }
            authSecret = prev.authSecret();
        } else if (auth.secret().isBlank()) {
            throw ApiException.badRequest("Enter the secret for the selected authentication.");
        } else {
            authSecret = auth.secret();
        }
        return new Secrets(body, headers, authSecret);
    }

    private List<Header> headersFor(List<HeaderRequest> requested, List<Header> stored) {
        if (requested == null) {
            return stored == null ? List.of() : stored;
        }
        if (requested.size() > 10) {
            throw ApiException.badRequest("A check can send at most 10 custom headers.");
        }
        List<Header> out = new ArrayList<>();
        for (HeaderRequest h : requested) {
            String name = h.name() == null ? "" : h.name().trim();
            if (!HEADER_NAME.matcher(name).matches()) {
                throw ApiException.badRequest("A header name has characters that are not allowed.");
            }
            String lower = name.toLowerCase(Locale.ROOT);
            if (FORBIDDEN_HEADERS.contains(lower) || lower.startsWith("proxy-")) {
                throw ApiException.badRequest("The header " + name + " is set by Pulse and cannot be overridden.");
            }
            String value = h.value();
            if (value == null) {
                value = stored == null ? null : stored.stream()
                        .filter(s -> s.name().equalsIgnoreCase(name)).map(Header::value).findFirst().orElse(null);
                if (value == null) {
                    throw ApiException.badRequest("Enter a value for the header " + name + ".");
                }
            }
            out.add(new Header(name, value));
        }
        return out;
    }

    private void assignNewToken(Monitor m, Instant now) {
        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        m.setHeartbeatTokenHash(sha256Hex(token));
        m.setHeartbeatTokenEnc(mapper.sealToken(m.getId(), token));
        m.setUpdatedAt(now);
    }

    /** Push heartbeats wait for their first ping, so the first deadline is one schedule plus the grace. */
    private Instant initialRun(Monitor m, Instant now) {
        if (m.getType() == Monitor.Type.HEARTBEAT && m.getHeartbeatMode() == Monitor.HeartbeatMode.PUSH) {
            return nextExpected(m, now).plusSeconds(m.getHeartbeatGraceSeconds());
        }
        return now;
    }

    /** The next time a job is expected to ping, measured from a given instant. Shared with the heartbeat service. */
    public static Instant nextExpected(Monitor m, Instant from) {
        if (m.getScheduleType() == Monitor.ScheduleType.CRON) {
            return Schedules.nextCron(m.getCronExpression(), m.getCronZone(), from);
        }
        return Schedules.nextInterval(m.getIntervalSeconds(), from, false);
    }

    private Set<UUID> validChannels(UUID userId, Set<UUID> requested) {
        Set<UUID> out = new LinkedHashSet<>();
        if (requested == null) {
            return out;
        }
        for (UUID channelId : requested) {
            if (channels.findByIdAndUserId(channelId, userId).isEmpty()) {
                throw ApiException.badRequest("One of the notification channels does not exist.");
            }
            out.add(channelId);
        }
        return out;
    }

    private static Set<String> validTags(Set<String> requested) {
        Set<String> out = new HashSet<>();
        if (requested == null) {
            return out;
        }
        for (String raw : requested) {
            String tag = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
            if (tag.isEmpty()) {
                continue;
            }
            if (!TAG.matcher(tag).matches()) {
                throw ApiException.badRequest("Tags use lowercase letters, digits, dot, dash and underscore, up to 40 characters.");
            }
            out.add(tag);
        }
        return out;
    }

    private static List<Integer> validDays(List<Integer> days, boolean defaults) {
        if (days == null || days.isEmpty()) {
            if (defaults) {
                return List.of(30, 14, 7, 1);
            }
            throw ApiException.badRequest("Enter at least one day before expiry to alert on.");
        }
        return days.stream().distinct().sorted().toList();
    }

    static String joinDays(List<Integer> days) {
        return MonitorMapper.joinDays(days);
    }

    private static String validHost(String raw) {
        String host = raw == null ? "" : raw.trim();
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        if (host.isEmpty() || host.length() > 255) {
            throw ApiException.badRequest("Enter a host name or IP address.");
        }
        boolean ok = host.contains(":") ? IP_LITERAL.matcher(host).matches() : HOSTNAME.matcher(host).matches();
        if (!ok) {
            throw ApiException.badRequest("The host must be a host name or IP address, without a scheme or path.");
        }
        return host;
    }

    private static int port(Integer value, int fallback) {
        int port = value == null ? fallback : value;
        if (port < 1 || port > 65535) {
            throw ApiException.badRequest("The port must be between 1 and 65535.");
        }
        return port;
    }

    private static String emptyToNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    private boolean folderPaused(UUID userId, UUID folderId) {
        return folders.findByIdAndUserId(folderId, userId).map(Folder::isPaused).orElse(false);
    }

    public static String sha256Hex(String value) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable on this JVM");
        }
    }

    Monitor owned(UUID userId, UUID id) {
        return monitors.findByIdAndUserId(id, userId).orElseThrow(ApiException::notFound);
    }

    List<Monitor> all(UUID userId) {
        return monitors.findByUserIdOrderByNameAsc(userId);
    }

}
