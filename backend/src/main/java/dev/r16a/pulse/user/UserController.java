package dev.r16a.pulse.user;

import dev.r16a.pulse.auth.AuthController.UserView;
import dev.r16a.pulse.auth.AuthService;
import dev.r16a.pulse.auth.SessionService;
import dev.r16a.pulse.common.security.PulseUser;
import jakarta.servlet.http.HttpServletRequest;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/me")
public class UserController {

    private final AuthService auth;
    private final SessionService sessions;

    public UserController(AuthService auth, SessionService sessions) {
        this.auth = auth;
        this.sessions = sessions;
    }

    public record ProfileUpdate(@NotBlank @Size(max = 64) String timeZone) {
    }

    public record PasswordChange(
            @NotBlank @Size(max = 256) String currentPassword,
            @NotBlank @Size(max = 256) String newPassword) {
        @Override
        public String toString() {
            return "PasswordChange[passwords=[redacted]]";
        }
    }

    @GetMapping
    public UserView me(@AuthenticationPrincipal PulseUser principal) {
        return UserView.of(auth.findActive(principal.id()));
    }

    @PatchMapping
    public UserView update(@AuthenticationPrincipal PulseUser principal, @Valid @RequestBody ProfileUpdate body) {
        AppUser user = auth.findActive(principal.id());
        auth.changeTimeZone(user, body.timeZone());
        return UserView.of(user);
    }

    @PostMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@AuthenticationPrincipal PulseUser principal, @Valid @RequestBody PasswordChange body,
                               HttpServletRequest request) {
        AppUser user = auth.findActive(principal.id());
        auth.changePassword(user, body.currentPassword(), body.newPassword());
        // A new password ends every other session, so a stolen cookie stops working.
        sessions.revokeOthers(principal.id(), request.getSession(false) == null ? null : request.getSession(false).getId());
    }

    @GetMapping("/sessions")
    public List<SessionService.SessionView> sessions(@AuthenticationPrincipal PulseUser principal, HttpServletRequest request) {
        return sessions.list(principal.id(), currentSessionId(request));
    }

    @DeleteMapping("/sessions/{handle}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@AuthenticationPrincipal PulseUser principal, @PathVariable String handle, HttpServletRequest request) {
        sessions.revoke(principal.id(), handle, currentSessionId(request));
    }

    private static String currentSessionId(HttpServletRequest request) {
        var session = request.getSession(false);
        return session == null ? "" : session.getId();
    }
}
