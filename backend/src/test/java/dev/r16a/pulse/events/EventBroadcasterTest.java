package dev.r16a.pulse.events;

import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the sends inline, so each assertion sees the result of the broadcast it triggered. A client that
 * throws on write must leave the registry and must not stop the other clients from getting the event.
 */
class EventBroadcasterTest {

    private final EventBroadcaster broadcaster = new EventBroadcaster(Runnable::run);

    /** Records every event written to it and never fails. */
    static class RecordingEmitter extends SseEmitter {
        final List<String> writes = new CopyOnWriteArrayList<>();
        volatile boolean completedWithError;

        RecordingEmitter() {
            super(0L);
        }

        @Override
        public void send(SseEventBuilder builder) throws IOException {
            writes.add("write");
        }

        @Override
        public synchronized void completeWithError(Throwable ex) {
            completedWithError = true;
        }
    }

    /** Behaves like a client whose connection has already gone away. */
    static class BrokenEmitter extends RecordingEmitter {
        @Override
        public void send(SseEventBuilder builder) throws IOException {
            throw new IOException("connection reset");
        }
    }

    @Test
    void aThrowingClientIsRemovedAndTheOthersStillGetTheEvent() {
        UUID user = UUID.randomUUID();
        RecordingEmitter healthy = new RecordingEmitter();
        BrokenEmitter broken = new BrokenEmitter();
        broadcaster.register(user, healthy);
        broadcaster.register(user, broken);
        assertEquals(2, broadcaster.subscriberCount(user));

        broadcaster.monitorChanged(user, "monitor-1", "DOWN", null, "2026-01-01T00:00:00Z");

        assertEquals(1, healthy.writes.size(), "the healthy client gets the event");
        assertEquals(1, broadcaster.subscriberCount(user), "only the broken client is removed");
        assertTrue(broken.completedWithError, "the broken client is completed with its error");
        assertFalse(healthy.completedWithError, "the healthy client is left open");
    }

    @Test
    void keepAliveRemovesADeadClientWithoutDisturbingTheOthers() {
        UUID user = UUID.randomUUID();
        RecordingEmitter healthy = new RecordingEmitter();
        broadcaster.register(user, healthy);
        broadcaster.register(user, new BrokenEmitter());

        broadcaster.keepAlive();

        assertEquals(1, broadcaster.subscriberCount(user));
        assertEquals(1, healthy.writes.size(), "the keep-alive reaches the healthy client");
    }

    @Test
    void anIncidentEventIsDeliveredToEveryClientOfTheUser() {
        UUID user = UUID.randomUUID();
        RecordingEmitter first = new RecordingEmitter();
        RecordingEmitter second = new RecordingEmitter();
        broadcaster.register(user, first);
        broadcaster.register(user, second);

        broadcaster.incidentChanged(user, "incident-1", "OPENED");

        assertEquals(1, first.writes.size());
        assertEquals(1, second.writes.size());
    }

    @Test
    void aClientOfAnotherUserIsNeverWrittenTo() {
        UUID owner = UUID.randomUUID();
        UUID stranger = UUID.randomUUID();
        RecordingEmitter strangerClient = new RecordingEmitter();
        broadcaster.register(stranger, strangerClient);

        broadcaster.monitorChanged(owner, "monitor-1", "UP", 12, "2026-01-01T00:00:00Z");

        assertTrue(strangerClient.writes.isEmpty());
        assertEquals(1, broadcaster.subscriberCount(stranger));
    }
}
