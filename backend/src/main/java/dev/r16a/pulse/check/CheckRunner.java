package dev.r16a.pulse.check;

import dev.r16a.pulse.monitor.Monitor;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Chooses the checker for a monitor type and enforces an overall deadline. The deadline is the
 * timeout plus a small margin, so a check that hangs in a blocking call still returns a DOWN result
 * on time, and the scheduler never waits on it.
 */
@Component
public class CheckRunner {

    private static final long MARGIN_MS = 5_000;

    private final HttpChecker http;
    private final TcpChecker tcp;
    private final TlsChecker tls;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public CheckRunner(HttpChecker http, TcpChecker tcp, TlsChecker tls) {
        this.http = http;
        this.tcp = tcp;
        this.tls = tls;
    }

    public CheckOutcome run(CheckInput in) {
        return switch (in.type()) {
            case HTTP, HEARTBEAT -> http.check(in);
            case TCP -> tcp.check(in);
            case TLS -> tls.check(in);
        };
    }

    public CheckOutcome runWithDeadline(CheckInput in) {
        return CompletableFuture.supplyAsync(() -> run(in), executor)
                .completeOnTimeout(CheckOutcome.down("timed out", null), in.timeoutMs() + MARGIN_MS, TimeUnit.MILLISECONDS)
                .exceptionally(e -> CheckOutcome.down("check failed unexpectedly", null))
                .join();
    }

    @PreDestroy
    void shutdown() {
        executor.close();
    }

    static boolean isHttpLike(Monitor.Type type) {
        return type == Monitor.Type.HTTP || type == Monitor.Type.HEARTBEAT;
    }
}
