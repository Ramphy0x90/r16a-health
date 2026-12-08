package dev.r16a.pulse.events;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * Live updates over Server-Sent Events, kept in memory per replica. Clients that connect to another
 * replica do not see these events, and the UI covers that with its 30 second poll fallback.
 *
 * Events are sent after the transaction that changed the data commits, so a client never reads a
 * state that was rolled back. The sends happen on their own virtual threads, so a slow or dead client
 * cannot hold up the scheduler or the request that caused the change. A keepalive comment every 25
 * seconds finds dead connections, and proxies do not close the stream as idle.
 */
@Component
public class EventBroadcaster {

    private static final Logger log = LoggerFactory.getLogger(EventBroadcaster.class);

    static final Duration LIFETIME = Duration.ofMinutes(30);

    private final Map<UUID, Set<SseEmitter>> emitters = new ConcurrentHashMap<>();
    private final Executor dispatch;

    @Autowired
    public EventBroadcaster() {
        this(Executors.newVirtualThreadPerTaskExecutor());
    }

    EventBroadcaster(Executor dispatch) {
        this.dispatch = dispatch;
    }

    public SseEmitter subscribe(UUID userId) {
        SseEmitter emitter = new SseEmitter(LIFETIME.toMillis());
        register(userId, emitter);
        try {
            emitter.send(SseEmitter.event().name("ready").data("{}", MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            drop(userId, emitter, e);
        }
        return emitter;
    }

    public void monitorChanged(UUID userId, String monitorId, String state, Integer latencyMs, String checkedAt) {
        String json = "{\"id\":\"" + monitorId + "\",\"state\":\"" + state + "\",\"latencyMs\":"
                + (latencyMs == null ? "null" : latencyMs) + ",\"checkedAt\":\"" + checkedAt + "\"}";
        afterCommit(() -> broadcast(userId, "monitor", json));
    }

    public void incidentChanged(UUID userId, String incidentId, String action) {
        String json = "{\"id\":\"" + incidentId + "\",\"action\":\"" + action + "\"}";
        afterCommit(() -> broadcast(userId, "incident", json));
    }

    /** Comments keep proxies from closing an idle stream, and a failed write removes a dead client. */
    @Scheduled(fixedRate = 25_000)
    void keepAlive() {
        submit(() -> emitters.forEach((userId, set) -> set.forEach(emitter ->
                deliver(userId, emitter, () -> SseEmitter.event().comment("keep-alive")))));
    }

    @PreDestroy
    void shutdown() {
        if (dispatch instanceof ExecutorService service) {
            service.close();
        }
    }

    /** Used by tests. Counts the live clients of one user. */
    int subscriberCount(UUID userId) {
        Set<SseEmitter> set = emitters.get(userId);
        return set == null ? 0 : set.size();
    }

    /** Adds an emitter to the registry and removes it when the connection ends for any reason. */
    void register(UUID userId, SseEmitter emitter) {
        emitters.computeIfAbsent(userId, k -> new CopyOnWriteArraySet<>()).add(emitter);
        emitter.onCompletion(() -> remove(userId, emitter));
        emitter.onTimeout(() -> remove(userId, emitter));
        emitter.onError(e -> remove(userId, emitter));
    }

    private void broadcast(UUID userId, String name, String json) {
        submit(() -> {
            Set<SseEmitter> set = emitters.get(userId);
            if (set == null) {
                return;
            }
            for (SseEmitter emitter : set) {
                deliver(userId, emitter, () -> SseEmitter.event().name(name).data(json, MediaType.APPLICATION_JSON));
            }
        });
    }

    /**
     * Writes one event to one client. A failure removes that client only, and the loop over the
     * others carries on. Completing the emitter with the error lets the servlet container release
     * the connection, and the handler logs that quietly.
     */
    private void deliver(UUID userId, SseEmitter emitter, Supplier<SseEmitter.SseEventBuilder> event) {
        try {
            emitter.send(event.get());
        } catch (IOException | IllegalStateException e) {
            drop(userId, emitter, e);
        }
    }

    private void drop(UUID userId, SseEmitter emitter, Exception cause) {
        remove(userId, emitter);
        try {
            emitter.completeWithError(cause);
        } catch (IllegalStateException alreadyDone) {
            // The emitter finished on its own, so there is nothing left to release.
        }
    }

    private void remove(UUID userId, SseEmitter emitter) {
        Set<SseEmitter> set = emitters.get(userId);
        if (set != null) {
            set.remove(emitter);
            if (set.isEmpty()) {
                emitters.remove(userId, set);
            }
        }
    }

    private void submit(Runnable work) {
        try {
            dispatch.execute(() -> {
                try {
                    work.run();
                } catch (RuntimeException e) {
                    log.warn("A live update could not be delivered: {}", e.getClass().getSimpleName());
                }
            });
        } catch (RuntimeException e) {
            log.warn("Live updates are not accepted right now: {}", e.getClass().getSimpleName());
        }
    }

    /**
     * Runs the broadcast once the change is committed. Nothing in here may throw into the commit,
     * because a failed live update must never roll back or fail a check that already happened.
     */
    private void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    safely(action);
                }
            });
        } else {
            safely(action);
        }
    }

    private static void safely(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException e) {
            log.warn("Live update hand-off failed: {}", e.getClass().getSimpleName());
        }
    }
}
