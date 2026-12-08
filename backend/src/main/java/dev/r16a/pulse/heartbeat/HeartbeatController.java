package dev.r16a.pulse.heartbeat;

import dev.r16a.pulse.common.error.ApiException;
import dev.r16a.pulse.common.web.ClientIpResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Public ping endpoint for jobs. It needs no session and no CSRF token, because a cron job cannot
 * hold either. The token in the path is the only credential. The body is capped at 10 KB, and only
 * the first kilobyte is stored.
 */
@RestController
@RequestMapping("/api/v1/hb")
public class HeartbeatController {

    static final int MAX_BODY = 10 * 1024;

    private final HeartbeatService heartbeats;
    private final ClientIpResolver ips;

    public HeartbeatController(HeartbeatService heartbeats, ClientIpResolver ips) {
        this.heartbeats = heartbeats;
        this.ips = ips;
    }

    @RequestMapping(value = "/{token}", method = {RequestMethod.GET, RequestMethod.HEAD, RequestMethod.POST},
            produces = MediaType.TEXT_PLAIN_VALUE)
    public String success(@PathVariable String token, HttpServletRequest request) {
        return handle(token, HeartbeatService.Kind.SUCCESS, request);
    }

    @RequestMapping(value = "/{token}/start", method = {RequestMethod.GET, RequestMethod.HEAD, RequestMethod.POST},
            produces = MediaType.TEXT_PLAIN_VALUE)
    public String start(@PathVariable String token, HttpServletRequest request) {
        return handle(token, HeartbeatService.Kind.START, request);
    }

    @RequestMapping(value = "/{token}/fail", method = {RequestMethod.GET, RequestMethod.HEAD, RequestMethod.POST},
            produces = MediaType.TEXT_PLAIN_VALUE)
    public String fail(@PathVariable String token, HttpServletRequest request) {
        return handle(token, HeartbeatService.Kind.FAIL, request);
    }

    private String handle(String token, HeartbeatService.Kind kind, HttpServletRequest request) {
        if (token == null || token.length() < 20 || token.length() > 100) {
            // Same answer as an unknown token, so the length of a token is not revealed either.
            return "OK\n";
        }
        String body = readBody(request);
        heartbeats.ping(token, kind, body, ips.resolve(request));
        return "OK\n";
    }

    private static String readBody(HttpServletRequest request) {
        if (request.getContentLengthLong() > MAX_BODY) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "The ping body is larger than 10 KB.");
        }
        try (InputStream in = request.getInputStream()) {
            byte[] bytes = in.readNBytes(MAX_BODY + 1);
            if (bytes.length > MAX_BODY) {
                throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "The ping body is larger than 10 KB.");
            }
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }
}
