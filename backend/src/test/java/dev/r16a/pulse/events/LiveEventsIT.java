package dev.r16a.pulse.events;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.CookieManager;
import java.net.CookieStore;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Two live clients for one user. One is closed mid-stream, and a heartbeat ping then changes a monitor's
 * state. The live client must get the event, the closed client must leave the registry, and the check
 * must be recorded without an error in the log.
 *
 * Needs PULSE_TEST_DATABASE_URL, as ServerFlowsIT does. Without it the class is skipped.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "PULSE_TEST_DATABASE_URL", matches = ".+")
@ExtendWith(OutputCaptureExtension.class)
class LiveEventsIT {

    private static final Pattern USER_ID = Pattern.compile("\"user\":\\{\"id\":\"([0-9a-f-]{36})\"");
    private static final Pattern PING_PATH = Pattern.compile("/api/v1/hb/([^\"/]+)");

    @LocalServerPort
    private int port;

    @Autowired
    private EventBroadcaster broadcaster;

    /** One open event stream, read on its own thread into a queue of lines. */
    private static final class Stream {
        final BlockingQueue<String> lines = new LinkedBlockingQueue<>();
        volatile InputStream body;
    }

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
                .header("Content-Type", "application/json");
        if (!method.equals("GET")) {
            builder.header("X-XSRF-TOKEN", csrf(cookies));
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private Stream openStream(HttpClient http) throws Exception {
        Stream stream = new Stream();
        HttpRequest request = HttpRequest.newBuilder(URI.create(base() + "/api/v1/events"))
                .header("Accept", "text/event-stream")
                .GET()
                .build();
        HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        assertEquals(200, response.statusCode());
        stream.body = response.body();
        Thread reader = Thread.ofVirtual().start(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(stream.body, StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    stream.lines.add(line);
                }
            } catch (IOException e) {
                // The stream was closed on purpose, or the server ended it. Either way the reader stops.
            }
        });
        assertTrue(reader.isAlive());
        return stream;
    }

    /** Waits until a line that starts with the prefix arrives, or fails after the timeout. */
    private static String awaitLine(Stream stream, String prefix, long seconds) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        while (System.nanoTime() < deadline) {
            String line = stream.lines.poll(200, TimeUnit.MILLISECONDS);
            if (line != null && line.startsWith(prefix)) {
                return line;
            }
        }
        throw new AssertionError("no line starting with " + prefix + " within " + seconds + "s");
    }

    @Test
    void aClosedClientIsRemovedAndTheLiveClientStillGetsTheEvent(CapturedOutput output) throws Exception {
        CookieManager cookies = new CookieManager();
        HttpClient http = HttpClient.newBuilder().cookieHandler(cookies).build();
        send(http, cookies, "GET", "/api/v1/auth/session", null);
        String username = "live" + UUID.randomUUID().toString().substring(0, 8);
        HttpResponse<String> registered = send(http, cookies, "POST", "/api/v1/auth/register",
                "{\"username\":\"" + username + "\",\"password\":\"correct horse battery staple\"}");
        assertTrue(registered.statusCode() == 200 || registered.statusCode() == 201, "register " + registered.statusCode());
        Matcher userMatch = USER_ID.matcher(registered.body());
        assertTrue(userMatch.find(), "the register response names the user");
        UUID userId = UUID.fromString(userMatch.group(1));

        HttpResponse<String> created = send(http, cookies, "POST", "/api/v1/monitors",
                "{\"name\":\"live check\",\"type\":\"HEARTBEAT\","
                        + "\"schedule\":{\"type\":\"INTERVAL\",\"intervalSeconds\":3600},"
                        + "\"heartbeat\":{\"mode\":\"PUSH\",\"graceSeconds\":300}}");
        assertEquals(201, created.statusCode(), created.body());
        String id = created.body().replaceAll(".*\"id\":\"([0-9a-f-]{36})\".*", "$1");
        Matcher pingMatch = PING_PATH.matcher(created.body());
        assertTrue(pingMatch.find(), "the monitor has a ping URL");
        String pingPath = "/api/v1/hb/" + pingMatch.group(1);

        Stream live = openStream(http);
        Stream dead = openStream(http);
        awaitLine(live, "event:ready", 10);
        awaitLine(dead, "event:ready", 10);
        assertEquals(2, broadcaster.subscriberCount(userId));

        // The dead client goes away before the state changes.
        dead.body.close();

        HttpClient anonymous = HttpClient.newHttpClient();
        anonymous.send(HttpRequest.newBuilder(URI.create(base() + pingPath)).GET().build(),
                HttpResponse.BodyHandlers.ofString());

        awaitLine(live, "event:monitor", 15);

        // The dead client is removed on the failed write, or on the next keep-alive if the first write
        // still succeeds into the socket buffer. Pings keep the broadcasts coming while we wait.
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(40);
        while (broadcaster.subscriberCount(userId) > 1 && System.nanoTime() < deadline) {
            anonymous.send(HttpRequest.newBuilder(URI.create(base() + pingPath)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            Thread.sleep(1_000);
        }
        assertEquals(1, broadcaster.subscriberCount(userId), "the closed client is removed from the registry");

        HttpResponse<String> detail = send(http, cookies, "GET", "/api/v1/dashboard/monitors/" + id, null);
        assertEquals(200, detail.statusCode(), detail.body());
        assertFalse(detail.body().contains("\"checks\":[]"), "the check was recorded");

        assertFalse(output.getAll().contains("ERROR"), "no error is logged for the disconnect");
        live.body.close();
    }
}
