package dev.r16a.pulse.notification;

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
@RequestMapping("/api/v1/channels")
public class ChannelController {

    private final ChannelService channels;

    public ChannelController(ChannelService channels) {
        this.channels = channels;
    }

    @GetMapping
    public List<ChannelService.ChannelView> list(@AuthenticationPrincipal PulseUser principal) {
        return channels.list(principal.id());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ChannelService.ChannelView create(@AuthenticationPrincipal PulseUser principal,
                                             @RequestBody ChannelService.ChannelRequest body) {
        return channels.create(principal.id(), body);
    }

    @PutMapping("/{id}")
    public ChannelService.ChannelView update(@AuthenticationPrincipal PulseUser principal, @PathVariable UUID id,
                                             @RequestBody ChannelService.ChannelRequest body) {
        return channels.update(principal.id(), id, body);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal PulseUser principal, @PathVariable UUID id) {
        channels.delete(principal.id(), id);
    }

    @PostMapping("/{id}/test")
    public Message test(@AuthenticationPrincipal PulseUser principal, @PathVariable UUID id) {
        return new Message(channels.test(principal.id(), id));
    }

    @GetMapping("/{id}/deliveries")
    public List<ChannelService.DeliveryView> deliveries(@AuthenticationPrincipal PulseUser principal, @PathVariable UUID id) {
        return channels.deliveries(principal.id(), id);
    }

    public record Message(String message) {
    }
}
