package dev.r16a.pulse.check;

import dev.r16a.pulse.common.config.PulseProperties;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Decides which addresses a monitor may connect to. Every outbound check resolves its name through
 * here, and the address that passed is the one connected to, so a DNS answer cannot change between
 * the check and the connection.
 *
 * Cloud metadata endpoints, link-local, multicast and the Pulse database host are always refused.
 * Loopback, private, shared address (CGNAT) and unique local ranges are refused unless
 * PULSE_ALLOW_PRIVATE_TARGETS is true, which is meant for homelab use.
 */
@Component
public class TargetGuard {

    private static final Set<String> METADATA_ADDRESSES = Set.of(
            "169.254.169.254", "169.254.170.2", "100.100.100.200", "fd00:ec2::254");

    private final boolean allowPrivate;
    private final String databaseHost;
    private final Set<InetAddress> databaseAddresses = new HashSet<>();

    public TargetGuard(PulseProperties properties) {
        this.allowPrivate = properties.allowPrivateTargets();
        this.databaseHost = hostOf(properties.databaseUrl());
        if (databaseHost != null) {
            try {
                for (InetAddress address : InetAddress.getAllByName(databaseHost)) {
                    databaseAddresses.add(address);
                }
            } catch (UnknownHostException e) {
                // The database may not resolve yet at startup. Its name is still refused below.
            }
        }
    }

    /** Resolves a host and returns only addresses that passed every rule. Throws when any answer is refused. */
    public InetAddress[] resolve(String host) throws UnknownHostException {
        if (host == null || host.isBlank()) {
            throw new TargetBlockedException("the host is empty");
        }
        if (databaseHost != null && host.toLowerCase(Locale.ROOT).equals(databaseHost)) {
            throw new TargetBlockedException("the host is not an allowed target");
        }
        InetAddress[] answers = InetAddress.getAllByName(host);
        List<InetAddress> allowed = new ArrayList<>();
        for (InetAddress address : answers) {
            check(address);
            allowed.add(address);
        }
        if (allowed.isEmpty()) {
            throw new UnknownHostException("name could not be resolved");
        }
        return allowed.toArray(new InetAddress[0]);
    }

    public SafeDnsResolver dnsResolver() {
        return new SafeDnsResolver(this);
    }

    private void check(InetAddress address) throws UnknownHostException {
        if (METADATA_ADDRESSES.contains(address.getHostAddress())) {
            throw new TargetBlockedException("cloud metadata addresses are never allowed");
        }
        if (databaseAddresses.contains(address)) {
            throw new TargetBlockedException("the database address is never allowed");
        }
        if (address.isLinkLocalAddress() || address.isMulticastAddress() || address.isAnyLocalAddress()) {
            throw new TargetBlockedException("link-local, multicast and unspecified addresses are never allowed");
        }
        if (!allowPrivate && isPrivate(address)) {
            throw new TargetBlockedException("private network addresses are not allowed on this server");
        }
    }

    static boolean isPrivate(InetAddress address) {
        // Link-local covers 169.254.0.0/16, where cloud metadata services live, and the IPv6 link-local block fe80 with prefix 10.
        // Any-local and multicast are never a valid web target.
        if (address.isSiteLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isAnyLocalAddress() || address.isMulticastAddress()) {
            return true;
        }
        byte[] raw = address.getAddress();
        if (raw.length == 4) {
            // 100.64.0.0/10 is shared address space used for carrier NAT.
            return (raw[0] & 0xFF) == 100 && (raw[1] & 0xC0) == 64;
        }
        // The IPv6 unique local block starts at fc00 with prefix 7.
        return (raw[0] & 0xFE) == 0xFC;
    }

    static String hostOf(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        try {
            String host = URI.create(url.trim()).getHost();
            return host == null ? null : host.toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** A refusal. It extends UnknownHostException so resolver callers handle it the same way as a miss. */
    public static class TargetBlockedException extends UnknownHostException {
        public TargetBlockedException(String reason) {
            super("target refused: " + reason);
        }
    }
}
