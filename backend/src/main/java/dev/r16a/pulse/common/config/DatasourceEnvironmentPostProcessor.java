package dev.r16a.pulse.common.config;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Turns the postgres style URLs from PULSE_DATABASE_URL and PULSE_MIGRATE_DATABASE_URL into
 * JDBC settings. The password is set as a property and never placed in the JDBC URL, so it
 * cannot show up in logs that print the datasource URL.
 *
 * Migrate mode is selected with --pulse.mode=migrate. That mode uses the owner URL, enables
 * Flyway, and turns off the web server and background workers. Rekey mode uses the runtime URL,
 * turns off the web server and background workers, and re-seals stored secrets under the current key.
 */
public class DatasourceEnvironmentPostProcessor implements EnvironmentPostProcessor {

    private static final String SOURCE = "pulse-datasource";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String mode = environment.getProperty("pulse.mode");
        boolean migrate = "migrate".equals(mode);
        boolean rekey = "rekey".equals(mode);
        String url = migrate
                ? environment.getProperty("pulse.migrate-database-url")
                : environment.getProperty("pulse.database-url");
        String name = migrate ? "PULSE_MIGRATE_DATABASE_URL" : "PULSE_DATABASE_URL";
        if (url == null || url.isBlank()) {
            throw new IllegalStateException(name + " is required");
        }
        Map<String, Object> props = new java.util.HashMap<>();
        try {
            URI uri = URI.create(url.trim());
            String scheme = uri.getScheme();
            if (!"postgres".equals(scheme) && !"postgresql".equals(scheme)) {
                throw new IllegalStateException(name + " must use the postgres:// scheme");
            }
            String host = uri.getHost();
            int port = uri.getPort() == -1 ? 5432 : uri.getPort();
            String path = uri.getPath() == null ? "" : uri.getPath();
            props.put("spring.datasource.url", "jdbc:postgresql://" + host + ":" + port + path);
            String userInfo = uri.getRawUserInfo();
            if (userInfo != null) {
                int colon = userInfo.indexOf(':');
                String user = colon < 0 ? userInfo : userInfo.substring(0, colon);
                String password = colon < 0 ? "" : userInfo.substring(colon + 1);
                props.put("spring.datasource.username", URLDecoder.decode(user, StandardCharsets.UTF_8));
                props.put("spring.datasource.password", URLDecoder.decode(password, StandardCharsets.UTF_8));
            }
        } catch (IllegalArgumentException e) {
            // The URI parser message can include the raw URL, which holds the password, so it is not rethrown.
            throw new IllegalStateException(name + " is not a valid URL");
        }

        if (migrate) {
            props.put("spring.flyway.enabled", "true");
            props.put("pulse.workers-enabled", "false");
            props.put("spring.main.web-application-type", "none");
            props.put("spring.jpa.hibernate.ddl-auto", "validate");
        } else {
            props.put("spring.flyway.enabled", "false");
        }
        if (rekey) {
            // Rekey runs with the runtime role, which already has the DML it needs, then exits.
            props.put("pulse.workers-enabled", "false");
            props.put("spring.main.web-application-type", "none");
        }
        environment.getPropertySources().addFirst(new MapPropertySource(SOURCE, props));
    }
}
