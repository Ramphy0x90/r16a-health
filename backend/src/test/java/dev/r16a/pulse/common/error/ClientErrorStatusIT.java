package dev.r16a.pulse.common.error;

import dev.r16a.pulse.IntegrationTestBase;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A request the client got wrong must get a 4xx problem response, never the generic 500. The requests are signed in, so the session has to live in a real database.
 */
class ClientErrorStatusIT extends IntegrationTestBase {
    @LocalServerPort
    private int port;

    @Test
    void aMalformedIdIsABadRequestAndAWrongMethodIsNotAllowed() throws Exception {
        CookieManager cookies = new CookieManager();
        HttpClient http = HttpClient.newBuilder().cookieHandler(cookies).build();
        String base = "http://localhost:" + port + "/api/v1";
        send(http, cookies, "GET", base + "/auth/session", null);
        String user = "err" + UUID.randomUUID().toString().substring(0, 8);
        HttpResponse<String> registered = send(http, cookies, "POST", base + "/auth/register",
                "{\"username\":\"" + user + "\",\"password\":\"correct horse battery staple\"}");
        assertEquals(201, registered.statusCode(), "register");

        assertEquals(400, send(http, cookies, "GET", base + "/monitors/not-a-uuid", null).statusCode(),
                "a path id that is not a UUID");
        assertEquals(405, send(http, cookies, "GET", base + "/monitors", null).statusCode(),
                "GET on a path that only accepts POST");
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
