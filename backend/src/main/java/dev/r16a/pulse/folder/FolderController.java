package dev.r16a.pulse.folder;

import dev.r16a.pulse.common.security.PulseUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/folders")
public class FolderController {

    private final FolderService folders;

    public FolderController(FolderService folders) {
        this.folders = folders;
    }

    public record FolderView(String id, String name, String parentId, int position, boolean paused, List<String> channelIds) {
        static FolderView of(Folder f) {
            return new FolderView(
                    f.getId().toString(),
                    f.getName(),
                    f.getParentId() == null ? null : f.getParentId().toString(),
                    f.getPosition(),
                    f.isPaused(),
                    f.getChannelIds().stream().map(UUID::toString).sorted().toList());
        }
    }

    public record FolderCreate(@NotBlank @Size(max = 80) String name, UUID parentId) {
    }

    public record FolderUpdate(@Size(max = 80) String name, UUID parentId, boolean moveToRoot, Integer position) {
    }

    public record ChannelSelection(Set<UUID> channelIds) {
    }

    @GetMapping
    public List<FolderView> list(@AuthenticationPrincipal PulseUser principal) {
        return folders.list(principal.id()).stream().map(FolderView::of).collect(Collectors.toList());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public FolderView create(@AuthenticationPrincipal PulseUser principal, @Valid @RequestBody FolderCreate body) {
        return FolderView.of(folders.create(principal.id(), body.name(), body.parentId()));
    }

    @PatchMapping("/{id}")
    public FolderView update(@AuthenticationPrincipal PulseUser principal, @PathVariable UUID id,
                             @Valid @RequestBody FolderUpdate body) {
        boolean moveRequested = body.parentId() != null || body.moveToRoot() || body.position() != null;
        return FolderView.of(folders.update(principal.id(), id, body.name(), moveRequested,
                body.parentId(), body.moveToRoot(), body.position()));
    }

    @PutMapping("/{id}/channels")
    public FolderView channels(@AuthenticationPrincipal PulseUser principal, @PathVariable UUID id,
                               @RequestBody ChannelSelection body) {
        return FolderView.of(folders.setChannels(principal.id(), id, body.channelIds() == null ? Set.of() : body.channelIds()));
    }

    @PostMapping("/{id}/pause")
    public FolderView pause(@AuthenticationPrincipal PulseUser principal, @PathVariable UUID id) {
        return FolderView.of(folders.setPaused(principal.id(), id, true));
    }

    @PostMapping("/{id}/resume")
    public FolderView resume(@AuthenticationPrincipal PulseUser principal, @PathVariable UUID id) {
        return FolderView.of(folders.setPaused(principal.id(), id, false));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal PulseUser principal, @PathVariable UUID id,
                       @RequestParam(required = false) FolderService.MonitorDisposition monitors) {
        folders.delete(principal.id(), id, monitors);
    }
}
