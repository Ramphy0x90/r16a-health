package dev.r16a.pulse.check;

import dev.r16a.pulse.monitor.MonitorSpecs.TlsSpec;
import org.springframework.stereotype.Component;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.UnknownHostException;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.Locale;

/**
 * TLS certificate check. It runs two handshakes. The first reads the leaf certificate with no
 * verification, so an expired or wrong certificate can still be measured. The second is a normal
 * verified handshake with hostname checking, using the JVM trust store. The JDK does the validation,
 * and the first handshake is only a probe for the expiry date and the fingerprint.
 */
@Component
public class TlsChecker {

    private final TargetGuard guard;

    public TlsChecker(TargetGuard guard) {
        this.guard = guard;
    }

    public CheckOutcome check(CheckInput in) {
        TlsSpec spec = in.tls();
        long started = System.nanoTime();
        InetAddress[] addresses;
        try {
            addresses = guard.resolve(spec.host());
        } catch (UnknownHostException e) {
            return CheckOutcome.down(e.getMessage(), elapsed(started));
        }
        String sni = spec.sni() == null || spec.sni().isBlank() ? spec.host() : spec.sni();
        X509Certificate leaf;
        try {
            leaf = leafCertificate(addresses, spec.port(), sni, in.timeoutMs());
        } catch (IOException e) {
            return CheckOutcome.down("could not open a TLS connection", elapsed(started));
        }
        TlsInfo info = TlsInfo.of(leaf);
        if (Instant.now().isAfter(info.expiresAt())) {
            return tlsOutcome(CheckOutcome.Status.DOWN, "certificate has expired", info, started);
        }
        try {
            verifiedHandshake(addresses, spec.port(), sni, in.timeoutMs());
        } catch (SSLException e) {
            String message = String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT);
            boolean hostname = message.contains("subject alternative") || message.contains("doesn't match")
                    || message.contains("does not match");
            return tlsOutcome(CheckOutcome.Status.DOWN,
                    hostname ? "hostname does not match the certificate" : "certificate is not trusted", info, started);
        } catch (IOException e) {
            return CheckOutcome.down("could not open a TLS connection", elapsed(started));
        }
        return tlsOutcome(CheckOutcome.Status.UP, null, info, started);
    }

    private static CheckOutcome tlsOutcome(CheckOutcome.Status status, String error, TlsInfo info, long started) {
        return new CheckOutcome(status, null, elapsed(started), null, error, null, info.expiresAt(), info.fingerprint());
    }

    private static X509Certificate leafCertificate(InetAddress[] addresses, int port, String sni, int timeoutMs)
            throws IOException {
        SSLContext context = unverifiedContext();
        IOException last = new IOException("no address accepted the connection");
        for (InetAddress address : addresses) {
            try (SSLSocket socket = open(context.getSocketFactory(), address, port, sni, timeoutMs, false)) {
                return (X509Certificate) socket.getSession().getPeerCertificates()[0];
            } catch (IOException e) {
                last = e;
            }
        }
        throw last;
    }

    private static void verifiedHandshake(InetAddress[] addresses, int port, String sni, int timeoutMs) throws IOException {
        SSLContext context;
        try {
            context = SSLContext.getDefault();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException("TLS is unavailable", e);
        }
        IOException last = new IOException("no address accepted the connection");
        for (InetAddress address : addresses) {
            try (SSLSocket socket = open(context.getSocketFactory(), address, port, sni, timeoutMs, true)) {
                return;
            } catch (SSLException e) {
                throw e;
            } catch (IOException e) {
                last = e;
            }
        }
        throw last;
    }

    private static SSLSocket open(SSLSocketFactory factory, InetAddress address, int port, String sni, int timeoutMs,
                                  boolean verifyHostname) throws IOException {
        Socket raw = new Socket();
        raw.connect(new InetSocketAddress(address, port), timeoutMs);
        raw.setSoTimeout(timeoutMs);
        SSLSocket socket = (SSLSocket) factory.createSocket(raw, sni, port, true);
        if (verifyHostname) {
            SSLParameters parameters = socket.getSSLParameters();
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            socket.setSSLParameters(parameters);
        }
        socket.startHandshake();
        return socket;
    }

    /** Accepts any chain on purpose. It is only used to read the leaf certificate, and verification happens in the second handshake. */
    private static SSLContext unverifiedContext() throws IOException {
        try {
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, new TrustManager[]{new X509TrustManager() {
                @Override
                public void checkClientTrusted(X509Certificate[] chain, String authType) {
                }

                @Override
                public void checkServerTrusted(X509Certificate[] chain, String authType) {
                }

                @Override
                public X509Certificate[] getAcceptedIssuers() {
                    return new X509Certificate[0];
                }
            }}, null);
            return context;
        } catch (java.security.GeneralSecurityException e) {
            throw new IOException("TLS is unavailable", e);
        }
    }

    static int elapsed(long startedNanos) {
        return (int) ((System.nanoTime() - startedNanos) / 1_000_000L);
    }
}
