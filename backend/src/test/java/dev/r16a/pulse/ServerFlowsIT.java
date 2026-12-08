package dev.r16a.pulse;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End to end checks against a running database. The database is provided through
 * PULSE_TEST_DATABASE_URL, and the other PULSE_* settings come from the environment, as in CI. Without
 * that variable the class is skipped, so a plain mvn verify needs no database.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "PULSE_TEST_DATABASE_URL", matches = ".+")
class ServerFlowsIT {

    @LocalServerPort
    private int port;

    private HttpClient client(CookieManager cookies) {
        return HttpClient.newBuilder().cookieHandler(cookies).build();
    }

    private String base() {
        return "http://localhost:" + port;
    }

    /** Fetches a fresh CSRF cookie, then sends the same value back as a header on mutating calls. */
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
                .header("Content-Type", "application/json");
        if (!method.equals("GET")) {
            builder.header("X-XSRF-TOKEN", csrf(cookies));
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private String register(CookieManager cookies, HttpClient http, String username) throws Exception {
        send(http, cookies, "GET", "/api/v1/auth/session", null);
        HttpResponse<String> response = send(http, cookies, "POST", "/api/v1/auth/register",
                "{\"username\":\"" + username + "\",\"password\":\"correct horse battery staple\"}");
        assertTrue(response.statusCode() == 200 || response.statusCode() == 201, "register " + response.statusCode());
        return username;
    }

    @Test
    void aMonitorBelongsToItsOwnerOnly() throws Exception {
        CookieManager ownerCookies = new CookieManager();
        HttpClient owner = client(ownerCookies);
        register(ownerCookies, owner, "owner" + UUID.randomUUID().toString().substring(0, 8));

        HttpResponse<String> created = send(owner, ownerCookies, "POST", "/api/v1/monitors",
                "{\"name\":\"nightly job\",\"type\":\"HEARTBEAT\","
                        + "\"schedule\":{\"type\":\"INTERVAL\",\"intervalSeconds\":3600},"
                        + "\"heartbeat\":{\"mode\":\"PUSH\",\"graceSeconds\":300}}");
        assertEquals(201, created.statusCode(), created.body());
        String id = created.body().replaceAll(".*\"id\":\"([0-9a-f-]{36})\".*", "$1");

        CookieManager strangerCookies = new CookieManager();
        HttpClient stranger = client(strangerCookies);
        register(strangerCookies, stranger, "stranger" + UUID.randomUUID().toString().substring(0, 8));

        HttpResponse<String> foreign = send(stranger, strangerCookies, "GET", "/api/v1/monitors/" + id, null);
        assertEquals(404, foreign.statusCode(), "a foreign id must look like a missing id");
    }

    @Test
    void anUnknownPingTokenGetsTheSameAnswerAsAValidOne() throws Exception {
        HttpClient anonymous = client(new CookieManager());
        HttpResponse<String> response = anonymous.send(
                HttpRequest.newBuilder(URI.create(base() + "/api/v1/hb/" + "x".repeat(40))).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        assertEquals("OK\n", response.body());
    }
}
