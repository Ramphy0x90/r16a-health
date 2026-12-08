package dev.r16a.pulse.auth;

import dev.r16a.pulse.common.security.PulseUser;
import dev.r16a.pulse.common.web.ClientIpResolver;
import dev.r16a.pulse.user.AppUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestMapping;

import java.util.List;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService auth;
    private final ClientIpResolver ips;
    private final SessionAuthenticationStrategy sessionStrategy;
    private final SecurityContextRepository contexts = new HttpSessionSecurityContextRepository();

    public AuthController(AuthService auth, ClientIpResolver ips, SessionAuthenticationStrategy sessionStrategy) {
        this.auth = auth;
        this.ips = ips;
        this.sessionStrategy = sessionStrategy;
    }

    public record LoginRequest(
            @NotBlank @Size(max = 32) String username,
            @NotBlank @Size(max = 256) String password) {
        @Override
        public String toString() {
            return "LoginRequest[username=" + username + ", password=[redacted]]";
        }
    }

    public record RegisterRequest(
            @NotBlank @Size(max = 32) String username,
            @NotBlank @Size(max = 256) String password) {
        @Override
        public String toString() {
            return "RegisterRequest[username=" + username + ", password=[redacted]]";
        }
    }

    public record UserView(String id, String username, String timeZone) {
        public static UserView of(AppUser user) {
            return new UserView(user.getId().toString(), user.getUsername(), user.getTimeZone());
        }
    }

    public record SessionState(boolean authenticated, UserView user) {
    }

    @GetMapping("/session")
    public SessionState session(@org.springframework.security.core.annotation.AuthenticationPrincipal PulseUser principal) {
        if (principal == null) {
            return new SessionState(false, null);
        }
        AppUser user = auth.findActive(principal.id());
        return new SessionState(true, UserView.of(user));
    }

    @PostMapping("/login")
    public UserView login(@Valid @RequestBody LoginRequest body, HttpServletRequest request, HttpServletResponse response) {
        AppUser user = auth.authenticate(body.username(), body.password(), ips.resolve(request));
        establish(user, request, response);
        return UserView.of(user);
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public UserView register(@Valid @RequestBody RegisterRequest body, HttpServletRequest request, HttpServletResponse response) {
        AppUser user = auth.register(body.username(), body.password());
        establish(user, request, response);
        return UserView.of(user);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest request, HttpServletResponse response) {
        Authentication current = SecurityContextHolder.getContext().getAuthentication();
        new SecurityContextLogoutHandler().logout(request, response, current);
    }

    private void establish(AppUser user, HttpServletRequest request, HttpServletResponse response) {
        PulseUser principal = new PulseUser(user.getId(), user.getUsername());
        UsernamePasswordAuthenticationToken authentication = UsernamePasswordAuthenticationToken.authenticated(
                principal, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
        // Changing the session id on sign in stops a session id planted before login from being reused.
        sessionStrategy.onAuthentication(authentication, request, response);
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);
    }
}
