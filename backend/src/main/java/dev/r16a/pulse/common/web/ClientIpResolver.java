package dev.r16a.pulse.common.web;

import dev.r16a.pulse.common.config.PulseProperties;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.web.util.matcher.IpAddressMatcher;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Finds the client address for rate limits. X-Forwarded-For is read only when the socket peer is
 * inside PULSE_TRUSTED_PROXY_CIDRS, and then the rightmost address that is not a trusted proxy is
 * used. With no trusted proxies configured, the socket address is always the client.
 */
@Component
public class ClientIpResolver {

    private final List<IpAddressMatcher> trusted = new ArrayList<>();

    public ClientIpResolver(PulseProperties properties) {
        String raw = properties.trustedProxyCidrs();
        if (raw != null && !raw.isBlank()) {
            for (String cidr : raw.split(",")) {
                String trimmed = cidr.trim();
                if (!trimmed.isEmpty()) {
                    trusted.add(new IpAddressMatcher(trimmed));
                }
            }
        }
    }

    public String resolve(HttpServletRequest request) {
        String peer = request.getRemoteAddr();
        if (!isTrusted(peer)) {
            return peer;
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded == null || forwarded.isBlank()) {
            return peer;
        }
        String[] hops = forwarded.split(",");
        for (int i = hops.length - 1; i >= 0; i--) {
            String hop = hops[i].trim();
            if (!hop.isEmpty() && !isTrusted(hop)) {
                return hop;
            }
        }
        return peer;
    }

    private boolean isTrusted(String address) {
        for (IpAddressMatcher matcher : trusted) {
            try {
                if (matcher.matches(address)) {
                    return true;
                }
            } catch (IllegalArgumentException e) {
                // A malformed header entry is not a proxy, so it is skipped instead of failing the request.
                return false;
            }
        }
        return false;
    }
}
