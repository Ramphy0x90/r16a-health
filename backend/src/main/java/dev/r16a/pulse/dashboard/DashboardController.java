package dev.r16a.pulse.dashboard;

import dev.r16a.pulse.common.security.PulseUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/dashboard")
public class DashboardController {

    private final DashboardService dashboard;

    public DashboardController(DashboardService dashboard) {
        this.dashboard = dashboard;
    }

    @GetMapping("/overview")
    public DashboardService.Overview overview(@AuthenticationPrincipal PulseUser principal,
                                              @RequestParam(required = false) String q,
                                              @RequestParam(required = false) String state,
                                              @RequestParam(required = false) String type,
                                              @RequestParam(required = false) String tag) {
        return dashboard.overview(principal.id(), q, state, type, tag);
    }

    @GetMapping("/monitors/{id}")
    public DashboardService.MonitorDetail detail(@AuthenticationPrincipal PulseUser principal, @PathVariable UUID id) {
        return dashboard.detail(principal.id(), id);
    }

    @GetMapping("/monitors/{id}/series")
    public List<DashboardService.SeriesPoint> series(@AuthenticationPrincipal PulseUser principal, @PathVariable UUID id,
                                                     @RequestParam(defaultValue = "24h") String range) {
        return dashboard.series(principal.id(), id, range);
    }
}
