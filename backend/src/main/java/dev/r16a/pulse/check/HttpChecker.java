package dev.r16a.pulse.check;

import dev.r16a.pulse.common.config.PulseProperties;
import dev.r16a.pulse.monitor.MonitorSpecs.Assertions;
import dev.r16a.pulse.monitor.MonitorSpecs.Header;
import dev.r16a.pulse.monitor.MonitorSpecs.HttpSpec;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.protocol.HttpClientContext;
import org.apache.hc.core5.http.ClassicHttpRequest;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.io.entity.ByteArrayEntity;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.io.support.ClassicRequestBuilder;
import org.apache.hc.core5.io.CloseMode;
import org.apache.hc.core5.util.Timeout;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSession;
import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;
import java.util.Base64;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * HTTP(S) check. Redirects are followed by hand so each hop is validated, the body is read with a
 * hard cap, and every connection goes through {@link TargetGuard}. A new client is built for each
 * check, so no pooled connection can keep an address that was valid for an earlier check.
 */
@Component
public class HttpChecker {

    static final int MAX_BODY_BYTES = 1 << 20;
    static final int MAX_SNIPPET_BYTES = 1024;
    static final String USER_AGENT_PREFIX = "Pulse/0.1.0 (+";

    private final TargetGuard guard;
    private final ObjectMapper mapper;
    private final String publicUrl;

    public HttpChecker(TargetGuard guard, ObjectMapper mapper, PulseProperties properties) {
        this.guard = guard;
        this.mapper = mapper;
        this.publicUrl = properties.publicUrl();
    }

    public CheckOutcome check(CheckInput in) {
        long started = System.nanoTime();
        HttpSpec spec = in.http();
        URI target;
        try {
            target = validateUrl(spec.url());
        } catch (IllegalArgumentException e) {
            return CheckOutcome.down(e.getMessage(), 0);
        }
        try (CloseableHttpClient client = newClient(in.timeoutMs())) {
            URI current = target;
            int hops = 0;
            while (true) {
                final URI request = current;
                final int redirectsSoFar = hops;
                final HttpClientContext context = HttpClientContext.create();
                Hop hop = client.execute(buildRequest(spec, in, request, sameOrigin(target, request)), context, response -> {
                    int code = response.getCode();
                    int latency = elapsedMs(started);
                    String location = response.getFirstHeader("Location") == null ? null : response.getFirstHeader("Location").getValue();
                    if (spec.followRedirects() && isRedirect(code) && location != null) {
                        if (redirectsSoFar >= spec.maxRedirects()) {
                            return Hop.final_(CheckOutcome.down("too many redirects", latency));
                        }
                        return Hop.redirect(request.resolve(location));
                    }
                    return Hop.final_(evaluate(in, response, context, code, latency));
                });
                if (hop.next() == null) {
                    return hop.outcome();
                }
                current = validateUrl(hop.next().toString());
                hops++;
            }
        } catch (SocketTimeoutException e) {
            return CheckOutcome.down("timed out", elapsedMs(started));
        } catch (TargetGuard.TargetBlockedException e) {
            return CheckOutcome.down(e.getMessage(), elapsedMs(started));
        } catch (UnknownHostException e) {
            return CheckOutcome.down("name could not be resolved", elapsedMs(started));
        } catch (javax.net.ssl.SSLException e) {
            return CheckOutcome.down("TLS handshake failed, the certificate is not trusted or does not match the host", elapsedMs(started));
        } catch (IOException e) {
            return CheckOutcome.down("connection failed", elapsedMs(started));
        } catch (RuntimeException e) {
            return CheckOutcome.down("check failed unexpectedly", elapsedMs(started));
        }
    }

    CheckOutcome evaluate(CheckInput in, ClassicHttpResponse response, HttpClientContext context, int code, int latency)
            throws IOException {
        HttpSpec spec = in.http();
        Assertions a = spec.assertions();
        Integer statusCode = code;
        TlsInfo tls = tlsOf(context);
        if (!StatusRanges.matches(spec.expectedStatus(), code)) {
            return withTls(CheckOutcome.assertion(AssertionRules.STATUS, statusCode, latency, snippet(response)), tls);
        }
        Map<String, String> headers = headersOf(response);
        if (a.headerName() != null && !a.headerName().isBlank()
                && !AssertionRules.headerHolds(a, headers.get(a.headerName().toLowerCase(Locale.ROOT)))) {
            return withTls(CheckOutcome.assertion(AssertionRules.HEADER, statusCode, latency, snippet(response)), tls);
        }
        boolean needsBody = hasText(a.bodyContains()) || hasText(a.bodyNotContains()) || hasText(a.jsonPath());
        String body = needsBody ? AssertionRules.decode(readLimited(response.getEntity(), MAX_BODY_BYTES)) : null;
        if (needsBody) {
            if (!AssertionRules.bodyContainsHolds(a, body)) {
                return withTls(CheckOutcome.assertion(AssertionRules.BODY_CONTAINS, statusCode, latency, body), tls);
            }
            if (!AssertionRules.bodyNotContainsHolds(a, body)) {
                return withTls(CheckOutcome.assertion(AssertionRules.BODY_NOT_CONTAINS, statusCode, latency, body), tls);
            }
            if (!AssertionRules.jsonPathHolds(mapper, a, body)) {
                return withTls(CheckOutcome.assertion(AssertionRules.JSON_PATH, statusCode, latency, body), tls);
            }
        }
        // A slow answer that satisfies every other assertion is degraded, not down.
        if (!AssertionRules.latencyHolds(a, latency)) {
            return withTls(new CheckOutcome(CheckOutcome.Status.DEGRADED, statusCode, latency,
                    AssertionRules.MAX_RESPONSE_MS, null, null, null, null), tls);
        }
        return withTls(new CheckOutcome(CheckOutcome.Status.UP, statusCode, latency, null, null, null, null, null), tls);
    }

    private CloseableHttpClient newClient(int timeoutMs) {
        var connectionManager = PoolingHttpClientConnectionManagerBuilder.create()
                .setDnsResolver(guard.dnsResolver())
                .setDefaultConnectionConfig(ConnectionConfig.custom()
                        .setConnectTimeout(Timeout.ofMilliseconds(Math.min(timeoutMs, 5_000)))
                        .setSocketTimeout(Timeout.ofMilliseconds(timeoutMs))
                        .build())
                .setMaxConnTotal(1)
                .setMaxConnPerRoute(1)
                .build();
        return HttpClients.custom()
                .setConnectionManager(connectionManager)
                .setConnectionManagerShared(false)
                .disableRedirectHandling()
                .disableAutomaticRetries()
                .disableCookieManagement()
                .setUserAgent(USER_AGENT_PREFIX + publicUrl + ")")
                .build();
    }

    /**
     * Stored headers, credentials and the body belong to the configured origin only. A redirect to
     * another host gets a bare request, so a redirect cannot carry the owner's token to a third party.
     */
    public static boolean sameOriginText(String a, String b) {
        try {
            return sameOrigin(URI.create(a.trim()), URI.create(b.trim()));
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static boolean sameOrigin(URI a, URI b) {
        return a.getScheme() != null && a.getScheme().equalsIgnoreCase(b.getScheme())
                && a.getHost() != null && a.getHost().equalsIgnoreCase(b.getHost())
                && effectivePort(a) == effectivePort(b);
    }

    private static int effectivePort(URI uri) {
        if (uri.getPort() != -1) {
            return uri.getPort();
        }
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    private static ClassicHttpRequest buildRequest(HttpSpec spec, CheckInput in, URI uri, boolean withSecrets) {
        ClassicRequestBuilder builder = ClassicRequestBuilder.create(spec.method()).setUri(uri);
        builder.addHeader("Accept", "*/*");
        if (!withSecrets) {
            return builder.build();
        }
        if (in.secrets() != null && in.secrets().headers() != null) {
            for (Header header : in.secrets().headers()) {
                builder.addHeader(header.name(), header.value());
            }
        }
        applyAuth(builder, spec, in);
        if (in.secrets() != null && hasText(in.secrets().body())) {
            String type = spec.bodyContentType() == null ? "application/json" : spec.bodyContentType();
            builder.setEntity(new ByteArrayEntity(in.secrets().body().getBytes(StandardCharsets.UTF_8),
                    ContentType.parse(type)));
        }
        return builder.build();
    }

    private static void applyAuth(ClassicRequestBuilder builder, HttpSpec spec, CheckInput in) {
        String type = spec.authType() == null ? "NONE" : spec.authType();
        String secret = in.secrets() == null ? null : in.secrets().authSecret();
        switch (type) {
            case "BEARER" -> builder.addHeader("Authorization", "Bearer " + secret);
            case "API_KEY" -> builder.addHeader(spec.authHeaderName(), secret);
            case "BASIC" -> {
                String raw = spec.authUsername() + ":" + secret;
                builder.addHeader("Authorization", "Basic " + Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8)));
            }
            default -> {
            }
        }
    }

    /** Only http and https, with no user information in the URL, and a host present. */
    public static URI validateUrl(String raw) {
        URI uri;
        try {
            uri = URI.create(raw.trim());
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new IllegalArgumentException("The URL is not valid.");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw new IllegalArgumentException("Only http and https URLs can be checked.");
        }
        if (uri.getUserInfo() != null) {
            throw new IllegalArgumentException("Put credentials in the authentication section, not in the URL.");
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IllegalArgumentException("The URL needs a host name.");
        }
        return uri;
    }

    private static boolean isRedirect(int code) {
        return code == 301 || code == 302 || code == 303 || code == 307 || code == 308;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isEmpty();
    }

    private static Map<String, String> headersOf(ClassicHttpResponse response) {
        Map<String, String> out = new HashMap<>();
        for (org.apache.hc.core5.http.Header header : response.getHeaders()) {
            out.putIfAbsent(header.getName().toLowerCase(Locale.ROOT), header.getValue());
        }
        return out;
    }

    private static byte[] readLimited(HttpEntity entity, int max) throws IOException {
        if (entity == null) {
            return new byte[0];
        }
        try (InputStream in = entity.getContent()) {
            return in.readNBytes(max);
        }
    }

    private static String snippet(ClassicHttpResponse response) {
        try {
            byte[] bytes = readLimited(response.getEntity(), MAX_SNIPPET_BYTES);
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    /** Certificate of the connection that produced this response, or null for plain http. */
    private static TlsInfo tlsOf(HttpClientContext context) {
        SSLSession session = context.getSSLSession();
        if (session == null) {
            return null;
        }
        try {
            java.security.cert.Certificate[] chain = session.getPeerCertificates();
            if (chain.length > 0 && chain[0] instanceof X509Certificate leaf) {
                return TlsInfo.of(leaf);
            }
        } catch (SSLPeerUnverifiedException e) {
            return null;
        }
        return null;
    }

    private static CheckOutcome withTls(CheckOutcome outcome, TlsInfo tls) {
        if (tls == null) {
            return outcome;
        }
        return new CheckOutcome(outcome.status(), outcome.statusCode(), outcome.latencyMs(), outcome.failedAssertion(),
                outcome.error(), outcome.bodySnippet(), tls.expiresAt(), tls.fingerprint());
    }

    private static int elapsedMs(long startedNanos) {
        return (int) ((System.nanoTime() - startedNanos) / 1_000_000L);
    }

    /** Either the final outcome, or the next hop when the response was a followed redirect. */
    record Hop(URI next, CheckOutcome outcome) {
        static Hop redirect(URI next) {
            return new Hop(next, null);
        }

        static Hop final_(CheckOutcome outcome) {
            return new Hop(null, outcome);
        }
    }
}
