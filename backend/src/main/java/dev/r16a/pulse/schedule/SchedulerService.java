package dev.r16a.pulse.schedule;

import dev.r16a.pulse.check.CheckInput;
import dev.r16a.pulse.check.CheckOutcome;
import dev.r16a.pulse.check.CheckRunner;
import dev.r16a.pulse.common.config.PulseProperties;
import dev.r16a.pulse.monitor.Monitor;
import dev.r16a.pulse.monitor.MonitorMapper;
import dev.r16a.pulse.monitor.MonitorRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;

/**
 * Drives every scheduled check. Once a second it claims due monitors, then runs each on a virtual
 * thread under a shared concurrency cap. The check runs outside any transaction, and its result is
 * written in a second short transaction.
 */
@Component
@ConditionalOnProperty(name = "pulse.workers-enabled", matchIfMissing = true)
public class SchedulerService {

    private static final Logger log = LoggerFactory.getLogger(SchedulerService.class);

    private final ScheduleClaimer claimer;
    private final CheckRunner runner;
    private final CheckRecorder recorder;
    private final MonitorRepository monitors;
    private final MonitorMapper mapper;
    private final TransactionTemplate transactions;
    private final Semaphore slots;
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();

    public SchedulerService(ScheduleClaimer claimer, CheckRunner runner, CheckRecorder recorder,
                            MonitorRepository monitors, MonitorMapper mapper, TransactionTemplate transactions,
                            PulseProperties properties) {
        this.claimer = claimer;
        this.runner = runner;
        this.recorder = recorder;
        this.monitors = monitors;
        this.mapper = mapper;
        this.transactions = transactions;
        this.slots = new Semaphore(properties.maxConcurrentChecks());
    }

    @Scheduled(fixedDelay = 1_000)
    public void tick() {
        List<ScheduleClaimer.Claim> claims = claimer.claimDue(Instant.now(), slots.availablePermits() + 50);
        for (ScheduleClaimer.Claim claim : claims) {
            workers.submit(() -> execute(claim));
        }
    }

    void execute(ScheduleClaimer.Claim claim) {
        try {
            slots.acquire();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        try {
            switch (claim.action()) {
                case RUN -> runScheduled(claim.id());
                case MISSED_HEARTBEAT -> recorder.recordMissed(claim.id(), Instant.now());
                case SKIP_MAINTENANCE -> {
                    // A window suppresses checks and alerts. The schedule moved on in the claim.
                }
            }
        } catch (RuntimeException e) {
            log.warn("Scheduled check for monitor {} could not be recorded", claim.id());
        } finally {
            slots.release();
        }
    }

    void runScheduled(UUID id) {
        Monitor m = transactions.execute(status -> monitors.findById(id).orElse(null));
        if (m == null || m.isPaused()) {
            return;
        }
        CheckInput input = mapper.checkInput(m);
        CheckOutcome outcome = runner.runWithDeadline(input);
        recorder.record(id, outcome, Instant.now(), false);
    }

    @PreDestroy
    void shutdown() {
        workers.close();
    }
}
