package dev.r16a.pulse.common.security;

import java.io.Serial;
import java.io.Serializable;
import java.security.Principal;
import java.util.UUID;

/**
 * The signed in account. The principal name is the user id, not the username, because Spring
 * Session indexes sessions by principal name and the id is what every query scopes by. Usernames
 * can change and ids cannot, so revoking a user's sessions always finds them.
 */
public record PulseUser(UUID id, String username) implements Principal, Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Override
    public String getName() {
        return id.toString();
    }
}
