package dev.r16a.pulse.monitor;

import dev.r16a.pulse.check.CheckOutcome;
import dev.r16a.pulse.common.security.PulseUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Monitor configuration and actions. Every call is scoped to the signed in user, so a foreign id is a 404. */
@RestController
@RequestMapping("/api/v1/monitors")
public class MonitorController {

    private final MonitorService monitors;

    public MonitorController(MonitorService monitors) {
        this.monitors = monitors;
    }

    @GetMapping("/{id}")
    public MonitorViews.MonitorView get(@AuthenticationPrincipal PulseUser principal, @PathVariable UUID id) {
        return monitors.get(principal.id(), id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MonitorViews.MonitorView create(@AuthenticationPrincipal PulseUser principal,
                                           @Valid @RequestBody MonitorViews.MonitorRequest body) {
        return monitors.create(principal.id(), body);
    }

    @PutMapping("/{id}")
    public MonitorViews.MonitorView update(@AuthenticationPrincipal PulseUser principal, @PathVariable UUID id,
                                           @Valid @RequestBody MonitorViews.MonitorRequest body) {
        return monitors.update(principal.id(), id, body);
    }

    @PostMapping("/{id}/duplicate")
    @ResponseStatus(HttpStatus.CREATED)
    public MonitorViews.MonitorView duplicate(@AuthenticationPrincipal PulseUser principal, @PathVariable UUID id) {
        return monitors.duplicate(principal.id(), id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal PulseUser principal, @PathVariable UUID id) {
        monitors.delete(principal.id(), id);
    }

    @PostMapping("/{id}/pause")
    public MonitorViews.MonitorView pause(@AuthenticationPrincipal PulseUser principal, @PathVariable UUID id) {
        return monitors.setPaused(principal.id(), id, true);
    }

    @PostMapping("/{id}/resume")
    public MonitorViews.MonitorView resume(@AuthenticationPrincipal PulseUser principal, @PathVariable UUID id) {
        return monitors.setPaused(principal.id(), id, false);
    }

    @PostMapping("/{id}/check")
    public CheckOutcome check(@AuthenticationPrincipal PulseUser principal, @PathVariable UUID id) {
        return monitors.checkNow(principal.id(), id);
    }

    /** Runs the form's settings once without saving. A monitorId lets an edit reuse its stored secrets. */
    @PostMapping("/test")
    public CheckOutcome test(@AuthenticationPrincipal PulseUser principal,
                             @RequestParam(required = false) UUID monitorId,
                             @Valid @RequestBody MonitorViews.MonitorRequest body) {
        return monitors.testUnsaved(principal.id(), monitorId, body);
    }

    @PostMapping("/{id}/token/rotate")
    public MonitorViews.MonitorView rotateToken(@AuthenticationPrincipal PulseUser principal, @PathVariable UUID id) {
        return monitors.rotateHeartbeatToken(principal.id(), id);
    }

    @PostMapping("/schedule/preview")
    public List<Instant> previewSchedule(@RequestBody MonitorViews.ScheduleRequest body) {
        return monitors.previewSchedule(body);
    }
}
