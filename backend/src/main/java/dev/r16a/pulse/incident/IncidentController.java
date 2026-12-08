package dev.r16a.pulse.incident;

import dev.r16a.pulse.common.security.PulseUser;
import dev.r16a.pulse.dashboard.DashboardService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/incidents")
public class IncidentController {

    private final DashboardService dashboard;

    public IncidentController(DashboardService dashboard) {
        this.dashboard = dashboard;
    }

    @GetMapping
    public List<DashboardService.IncidentView> list(
            @AuthenticationPrincipal PulseUser principal,
            @RequestParam(required = false) String state,
            @RequestParam(required = false) UUID folderId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        return dashboard.incidents(principal.id(), state, folderId, from, to);
    }
}
