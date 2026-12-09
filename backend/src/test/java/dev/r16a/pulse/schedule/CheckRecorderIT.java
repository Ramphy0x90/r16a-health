package dev.r16a.pulse.schedule;

import dev.r16a.pulse.IntegrationTestBase;

import dev.r16a.pulse.check.CheckOutcome;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stores check results against the real database. A TLS result carries a certificate expiry, which
 * is a timestamptz bound from an Instant, so this class fails when that bind is wrong.
 * Runs against the Testcontainers PostgreSQL that IntegrationTestBase starts.
 */
class CheckRecorderIT extends IntegrationTestBase {
    @LocalServerPort
    private int port;

    @Autowired
    private CheckRecorder recorder;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void aTlsResultWithAnExpiryIsStored() throws Exception {
        CookieManager cookies = new CookieManager();
        HttpClient http = HttpClient.newBuilder().cookieHandler(cookies).build();
        String base = "http://localhost:" + port + "/api/v1";
        send(http, cookies, "GET", base + "/auth/session", null);
        String user = "rec" + UUID.randomUUID().toString().substring(0, 8);
        HttpResponse<String> registered = send(http, cookies, "POST", base + "/auth/register",
                "{\"username\":\"" + user + "\",\"password\":\"correct horse battery staple\"}");
        assertEquals(201, registered.statusCode(), "register " + registered.body());

        HttpResponse<String> created = send(http, cookies, "POST", base + "/monitors",
                "{\"name\":\"tls\",\"type\":\"TLS\",\"schedule\":{\"type\":\"INTERVAL\",\"intervalSeconds\":300},"
                        + "\"tls\":{\"host\":\"tls.example.test\",\"port\":443}}");
        assertEquals(201, created.statusCode(), "create");
        UUID monitorId = UUID.fromString(created.body().replaceAll("(?s).*?\"id\":\"([0-9a-f-]{36})\".*", "$1"));

        Instant now = Instant.now();
        CheckOutcome outcome = new CheckOutcome(CheckOutcome.Status.DOWN, null, 12, null,
                "The certificate has expired.", null, now.minus(Duration.ofDays(1)),
                "a".repeat(64));
        recorder.record(monitorId, outcome, now, true);

        int stored = jdbc.sql("select count(*) from check_result where monitor_id = :id and tls_expires_at is not null")
                .param("id", monitorId)
                .query(Integer.class)
                .single();
        assertEquals(1, stored, "one TLS result with an expiry is stored");
        assertTrue(stored > 0);
    }

    private HttpResponse<String> send(HttpClient http, CookieManager cookies, String method, String url, String json)
            throws Exception {
        HttpRequest.BodyPublisher body = json == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8);
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .method(method, body)
                .header("Content-Type", "application/json")
                .header("Origin", PUBLIC_ORIGIN);
        if (!method.equals("GET")) {
            builder.header("X-XSRF-TOKEN", cookies.getCookieStore().getCookies().stream()
                    .filter(c -> c.getName().equals("XSRF-TOKEN"))
                    .map(HttpCookie::getValue)
                    .findFirst()
                    .orElseThrow());
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
