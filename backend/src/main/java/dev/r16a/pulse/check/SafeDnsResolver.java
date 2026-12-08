package dev.r16a.pulse.check;

import org.apache.hc.client5.http.DnsResolver;

import java.net.InetAddress;
import java.net.UnknownHostException;

/** Adapts {@link TargetGuard} to the HttpClient resolver hook, so pooled connections use validated addresses only. */
public final class SafeDnsResolver implements DnsResolver {

    private final TargetGuard guard;

    SafeDnsResolver(TargetGuard guard) {
        this.guard = guard;
    }

    @Override
    public InetAddress[] resolve(String host) throws UnknownHostException {
        return guard.resolve(host);
    }

    @Override
    public String resolveCanonicalHostname(String host) {
        return host;
    }
}
