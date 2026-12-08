package dev.r16a.pulse.check;

import dev.r16a.pulse.monitor.MonitorSpecs.TcpSpec;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.UnknownHostException;

/** TCP port check. UP when a connection to one of the validated addresses opens within the timeout. */
@Component
public class TcpChecker {

    private final TargetGuard guard;

    public TcpChecker(TargetGuard guard) {
        this.guard = guard;
    }

    public CheckOutcome check(CheckInput in) {
        TcpSpec spec = in.tcp();
        long started = System.nanoTime();
        InetAddress[] addresses;
        try {
            addresses = guard.resolve(spec.host());
        } catch (UnknownHostException e) {
            return CheckOutcome.down(e.getMessage(), elapsed(started));
        }
        String lastError = "connection failed";
        for (InetAddress address : addresses) {
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(address, spec.port()), in.timeoutMs());
                return new CheckOutcome(CheckOutcome.Status.UP, null, elapsed(started), null, null, null, null, null);
            } catch (java.net.SocketTimeoutException e) {
                lastError = "timed out";
            } catch (IOException e) {
                lastError = "connection refused or unreachable";
            }
        }
        return CheckOutcome.down(lastError, elapsed(started));
    }

    static int elapsed(long startedNanos) {
        return (int) ((System.nanoTime() - startedNanos) / 1_000_000L);
    }
}
