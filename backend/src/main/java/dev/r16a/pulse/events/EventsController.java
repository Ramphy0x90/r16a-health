package dev.r16a.pulse.events;

import dev.r16a.pulse.common.security.PulseUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/v1/events")
public class EventsController {

    private final EventBroadcaster broadcaster;

    public EventsController(EventBroadcaster broadcaster) {
        this.broadcaster = broadcaster;
    }

    @GetMapping(produces = "text/event-stream")
    public SseEmitter stream(@AuthenticationPrincipal PulseUser principal) {
        return broadcaster.subscribe(principal.id());
    }
}
