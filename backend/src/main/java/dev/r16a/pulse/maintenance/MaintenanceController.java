package dev.r16a.pulse.maintenance;

import dev.r16a.pulse.common.security.PulseUser;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/maintenance")
public class MaintenanceController {

    private final MaintenanceService maintenance;

    public MaintenanceController(MaintenanceService maintenance) {
        this.maintenance = maintenance;
    }

    @GetMapping
    public List<MaintenanceService.WindowView> list(@AuthenticationPrincipal PulseUser principal) {
        return maintenance.list(principal.id());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MaintenanceService.WindowView create(@AuthenticationPrincipal PulseUser principal,
                                                @RequestBody MaintenanceService.WindowRequest body) {
        return maintenance.create(principal.id(), body);
    }

    @PutMapping("/{id}")
    public MaintenanceService.WindowView update(@AuthenticationPrincipal PulseUser principal, @PathVariable UUID id,
                                                @RequestBody MaintenanceService.WindowRequest body) {
        return maintenance.update(principal.id(), id, body);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal PulseUser principal, @PathVariable UUID id) {
        maintenance.delete(principal.id(), id);
    }
}
