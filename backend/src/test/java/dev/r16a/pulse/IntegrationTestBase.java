package dev.r16a.pulse;

import org.flywaydb.core.Flyway;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.security.SecureRandom;
import java.util.Base64;

/**
 * Base class for every end to end test. It starts one PostgreSQL container for the whole test JVM,
 * applies the real migrations to it, and points the application at it. A missing Docker daemon fails
 * the test run. It never skips, so a green run always means the SQL ran.
 *
 * The container user owns the schema and also runs the application, so the owner and runtime role
 * split is not exercised here. The compose stack covers that split.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class IntegrationTestBase {

    /** Must equal the origin the CSRF filter checks against the Origin header. */
    protected static final String PUBLIC_ORIGIN = "http://localhost:8081";

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse(System.getProperty("pulse.test.postgres.image", "postgres:15")));

    static {
        POSTGRES.start();
        // The datasource post processor reads these before @DynamicPropertySource values exist, so
        // they are system properties, which are part of the environment from the start.
        String url = "postgres://" + POSTGRES.getUsername() + ":" + POSTGRES.getPassword() + "@"
                + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + POSTGRES.getDatabaseName();
        System.setProperty("pulse.database-url", url);
        System.setProperty("pulse.migrate-database-url", url);
    }

    @DynamicPropertySource
    static void application(DynamicPropertyRegistry registry) {
        migrate();
        registry.add("pulse.public-url", () -> PUBLIC_ORIGIN);
        registry.add("pulse.allowed-origins", () -> PUBLIC_ORIGIN);
        registry.add("pulse.registration-enabled", () -> "true");
        registry.add("pulse.dev-insecure-cookie", () -> "true");
        registry.add("pulse.encryption-key", IntegrationTestBase::randomKey);
    }

    private static void migrate() {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();
    }

    /** A fresh key per run, so no key value lives in the repository. */
    private static String randomKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }
}
