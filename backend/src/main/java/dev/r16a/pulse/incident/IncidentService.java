package dev.r16a.pulse.incident;

import dev.r16a.pulse.common.error.ApiException;
import dev.r16a.pulse.events.EventBroadcaster;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class IncidentService {

    private final IncidentRepository incidents;
    private final EventBroadcaster events;

    public IncidentService(IncidentRepository incidents, EventBroadcaster events) {
        this.incidents = incidents;
        this.events = events;
    }

    /** Opens an incident unless one is already open for the monitor, which the partial unique index also enforces. */
    @Transactional
    public Incident open(UUID userId, UUID monitorId, String cause, Instant now) {
        return incidents.findFirstByMonitorIdAndResolvedAtIsNull(monitorId).orElseGet(() -> {
            Incident incident = new Incident(UUID.randomUUID(), userId, monitorId, now, truncate(cause));
            incidents.saveAndFlush(incident);
            events.incidentChanged(userId, incident.getId().toString(), "OPEN");
            return incident;
        });
    }

    @Transactional
    public Incident resolve(UUID monitorId, Instant now) {
        return incidents.findFirstByMonitorIdAndResolvedAtIsNull(monitorId).map(incident -> {
            incident.setResolvedAt(now);
            events.incidentChanged(incident.getUserId(), incident.getId().toString(), "RESOLVED");
            return incident;
        }).orElse(null);
    }

    @Transactional(readOnly = true)
    public Incident owned(UUID userId, UUID id) {
        return incidents.findByIdAndUserId(id, userId).orElseThrow(ApiException::notFound);
    }

    static String truncate(String value) {
        if (value == null) {
            return null;
        }
        return value.length() <= 500 ? value : value.substring(0, 500);
    }
}
