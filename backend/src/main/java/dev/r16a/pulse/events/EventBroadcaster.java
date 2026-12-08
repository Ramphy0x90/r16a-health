package dev.r16a.pulse.events;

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

/**
 * Live updates over Server-Sent Events, kept in memory per replica. Clients that connect to another
 * replica do not see these events, and the UI covers that with its 30 second poll fallback.
 *
 * Events are sent after the transaction that changed the data commits, so a client never reads a
 * state that was rolled back.
 */
@Component
public class EventBroadcaster {

    private static final Duration LIFETIME = Duration.ofMinutes(30);

    private final Map<UUID, Set<SseEmitter>> emitters = new ConcurrentHashMap<>();

    public SseEmitter subscribe(UUID userId) {
        SseEmitter emitter = new SseEmitter(LIFETIME.toMillis());
        emitters.computeIfAbsent(userId, k -> new CopyOnWriteArraySet<>()).add(emitter);
        Runnable remove = () -> remove(userId, emitter);
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(e -> remove.run());
        try {
            emitter.send(SseEmitter.event().name("ready").data("{}", MediaType.APPLICATION_JSON));
        } catch (IOException e) {
            remove.run();
        }
        return emitter;
    }

    public void monitorChanged(UUID userId, String monitorId, String state, Integer latencyMs, String checkedAt) {
        String json = "{\"id\":\"" + monitorId + "\",\"state\":\"" + state + "\",\"latencyMs\":"
                + (latencyMs == null ? "null" : latencyMs) + ",\"checkedAt\":\"" + checkedAt + "\"}";
        afterCommit(() -> send(userId, "monitor", json));
    }

    public void incidentChanged(UUID userId, String incidentId, String action) {
        String json = "{\"id\":\"" + incidentId + "\",\"action\":\"" + action + "\"}";
        afterCommit(() -> send(userId, "incident", json));
    }

    @Scheduled(fixedRate = 25_000)
    void keepAlive() {
        emitters.forEach((userId, set) -> set.forEach(emitter -> {
            try {
                emitter.send(SseEmitter.event().comment("keep-alive"));
            } catch (IOException e) {
                remove(userId, emitter);
            }
        }));
    }

    private void send(UUID userId, String name, String json) {
        Set<SseEmitter> set = emitters.get(userId);
        if (set == null) {
            return;
        }
        for (SseEmitter emitter : set) {
            try {
                emitter.send(SseEmitter.event().name(name).data(json, MediaType.APPLICATION_JSON));
            } catch (IOException | IllegalStateException e) {
                remove(userId, emitter);
            }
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

    private static void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
