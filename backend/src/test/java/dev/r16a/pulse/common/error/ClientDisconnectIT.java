package dev.r16a.pulse.common.error;

import dev.r16a.pulse.IntegrationTestBase;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.io.InputStream;
import java.net.CookieManager;
import java.net.CookieStore;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A client that disconnects while the overview is being written must not produce an ERROR. The response is
 * made large with many monitors, and the client reads a few bytes and closes the socket.
 *
 * Runs against the Testcontainers PostgreSQL that IntegrationTestBase starts.
 */
@ExtendWith(OutputCaptureExtension.class)
class ClientDisconnectIT extends IntegrationTestBase {

    private static final int MONITORS = 300;

    @LocalServerPort
    private int port;

    private String base() {
        return "http://localhost:" + port;
    }

    private static String csrf(CookieManager cookies) {
        CookieStore store = cookies.getCookieStore();
        return store.getCookies().stream()
                .filter(c -> c.getName().equals("XSRF-TOKEN"))
                .map(HttpCookie::getValue)
                .findFirst()
                .orElseThrow();
    }

    private HttpResponse<String> send(HttpClient http, CookieManager cookies, String method, String path, String json)
            throws Exception {
        HttpRequest.BodyPublisher body = json == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8);
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(base() + path))
                .method(method, body)
                .header("Content-Type", "application/json")
                .header("Origin", "http://localhost:8081");
        if (!method.equals("GET")) {
            builder.header("X-XSRF-TOKEN", csrf(cookies));
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void aClientThatLeavesDuringALargeResponseLogsNoError(CapturedOutput output) throws Exception {
        CookieManager cookies = new CookieManager();
        HttpClient http = HttpClient.newBuilder().cookieHandler(cookies).build();
        send(http, cookies, "GET", "/api/v1/auth/session", null);
        String username = "bulk" + UUID.randomUUID().toString().substring(0, 8);
        HttpResponse<String> registered = send(http, cookies, "POST", "/api/v1/auth/register",
                "{\"username\":\"" + username + "\",\"password\":\"correct horse battery staple\"}");
        assertTrue(registered.statusCode() == 200 || registered.statusCode() == 201, "register " + registered.statusCode());

        String longName = "bulk monitor with a long descriptive name ".repeat(3).substring(0, 100);
        for (int i = 0; i < MONITORS; i++) {
            HttpResponse<String> created = send(http, cookies, "POST", "/api/v1/monitors",
                    "{\"name\":\"" + longName + " " + i + "\",\"type\":\"HEARTBEAT\","
                            + "\"schedule\":{\"type\":\"INTERVAL\",\"intervalSeconds\":3600},"
                            + "\"heartbeat\":{\"mode\":\"PUSH\",\"graceSeconds\":300}}");
            assertEquals(201, created.statusCode(), created.body());
        }

        // Read a little of the overview, then leave while the server still has most of it to write.
        HttpRequest request = HttpRequest.newBuilder(URI.create(base() + "/api/v1/dashboard/overview"))
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        assertEquals(200, response.statusCode());
        try (InputStream body = response.body()) {
            assertEquals(false, body.read() < 0, "the response has content");
        }

        // The server notices the closed socket while it writes. Give it time to finish that work.
        Thread.sleep(2_000);

        assertFalse(output.getAll().contains("ERROR"), "a client that leaves must not produce an ERROR");
        assertFalse(output.getAll().contains("Unhandled error"), "a client that leaves must not reach the generic handler");
    }
}
