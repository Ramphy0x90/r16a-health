package dev.r16a.pulse.common.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.session.jdbc.config.annotation.web.http.EnableJdbcHttpSession;

/**
 * Keeps sessions in PostgreSQL so every replica sees them and a restart does not sign users out.
 * Declared here rather than left to Boot's session auto-configuration, which this build does not
 * pull in. The idle timeout matches spring.session.timeout, so the two cannot drift apart.
 */
@Configuration
@EnableJdbcHttpSession(maxInactiveIntervalInSeconds = 12 * 60 * 60)
public class SessionConfig {
}
