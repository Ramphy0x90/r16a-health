package dev.r16a.pulse.auth;

import dev.r16a.pulse.common.config.PulseProperties;
import dev.r16a.pulse.common.error.ApiException;
import dev.r16a.pulse.user.AppUser;
import dev.r16a.pulse.user.AppUserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.regex.Pattern;

@Service
public class AuthService {

    private static final int HASH_WAIT_SECONDS = 5;
    /** Two concurrent hashes keep peak memory near 128 MiB, which fits the 512 MiB container limit. */
    private final Semaphore hashing = new Semaphore(2);
    private static final Pattern USERNAME = Pattern.compile("[a-z0-9][a-z0-9_.-]{2,31}");
    private static final int PASSWORD_MIN = 12;
    private static final int PASSWORD_MAX = 256;
    /** Fixed key for the advisory lock that serialises registration, so two first users cannot both be created. */
    private static final long REGISTRATION_LOCK = 4_242_001L;

    private final AppUserRepository users;
    private final PasswordEncoder encoder;
    private final LoginThrottle throttle;
    private final PulseProperties properties;
    private final JdbcClient jdbc;
    private final String dummyHash;

    public AuthService(AppUserRepository users, PasswordEncoder encoder, LoginThrottle throttle,
                       PulseProperties properties, JdbcClient jdbc) {
        this.users = users;
        this.encoder = encoder;
        this.throttle = throttle;
        this.properties = properties;
        this.jdbc = jdbc;
        // Checking a password against this hash when the username does not exist keeps response time
        // the same for known and unknown accounts.
        this.dummyHash = encoder.encode(UUID.randomUUID().toString());
    }

    public AppUser findActive(UUID id) {
        return users.findById(id).orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Sign in to continue."));
    }

    public AppUser authenticate(String username, String password, String address) {
        String normalized = normalizeUsername(username);
        throttle.assertNotLocked(normalized, address);
        Optional<AppUser> found = users.findByUsername(normalized);
        boolean matches = verify(password, found.map(AppUser::getPasswordHash).orElse(dummyHash));
        if (found.isEmpty() || !matches) {
            throttle.recordFailure(normalized, address);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Username or password is incorrect.");
        }
        throttle.clearAccount(normalized);
        return found.get();
    }

    @Transactional
    public AppUser register(String username, String password) {
        String normalized = normalizeUsername(username);
        validatePassword(password);
        if (!USERNAME.matcher(normalized).matches()) {
            throw ApiException.badRequest("Usernames are 3 to 32 characters: lowercase letters, digits, dot, dash or underscore.");
        }
        jdbc.sql("select pg_advisory_xact_lock(:key)").param("key", REGISTRATION_LOCK).query().singleValue();
        if (users.count() > 0 && !properties.registrationEnabled()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Registration is turned off on this server.");
        }
        if (users.findByUsername(normalized).isPresent()) {
            throw ApiException.conflict("That username is already taken.");
        }
        AppUser user = new AppUser(UUID.randomUUID(), normalized, hash(password), "UTC", Instant.now());
        return users.saveAndFlush(user);
    }

    @Transactional
    public void changePassword(AppUser user, String currentPassword, String newPassword) {
        if (!verify(currentPassword, user.getPasswordHash())) {
            throw ApiException.badRequest("The current password is incorrect.");
        }
        validatePassword(newPassword);
        if (verify(newPassword, user.getPasswordHash())) {
            throw ApiException.badRequest("Choose a password that is different from the current one.");
        }
        user.setPasswordHash(hash(newPassword));
        users.save(user);
    }

    public void changeTimeZone(AppUser user, String zone) {
        try {
            ZoneId.of(zone);
        } catch (RuntimeException e) {
            throw ApiException.badRequest("That time zone is not recognised. Use a name such as Europe/Rome.");
        }
        user.setTimeZone(zone);
        users.save(user);
    }

    static String normalizeUsername(String username) {
        return username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
    }

    static void validatePassword(String password) {
        if (password == null || password.length() < PASSWORD_MIN) {
            throw ApiException.badRequest("Passwords need at least " + PASSWORD_MIN + " characters.");
        }
        if (password.length() > PASSWORD_MAX) {
            throw ApiException.badRequest("Passwords can be at most " + PASSWORD_MAX + " characters.");
        }
    }

    /**
     * Argon2 uses 64 MiB per call, so the number of hashes running at once is capped. A request
     * that cannot get a slot in a few seconds is refused, which keeps a flood of sign ins from
     * exhausting the heap.
     */
    private boolean verify(CharSequence raw, String stored) {
        return gated(() -> encoder.matches(raw, stored));
    }

    private String hash(CharSequence raw) {
        return gated(() -> encoder.encode(raw));
    }

    private <T> T gated(Supplier<T> work) {
        boolean acquired;
        try {
            acquired = hashing.tryAcquire(HASH_WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw ApiException.tooManyRequests("Too many sign in attempts are being checked. Try again shortly.");
        }
        if (!acquired) {
            throw ApiException.tooManyRequests("Too many sign in attempts are being checked. Try again shortly.");
        }
        try {
            return work.get();
        } finally {
            hashing.release();
        }
    }
}
