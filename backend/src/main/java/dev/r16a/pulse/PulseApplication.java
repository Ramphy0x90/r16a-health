package dev.r16a.pulse;

import dev.r16a.pulse.common.config.PulseProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Arrays;

@SpringBootApplication
@EnableScheduling
@ConfigurationPropertiesScan
public class PulseApplication {

    public static void main(String[] args) {
        if (args.length > 0 && "healthcheck".equals(args[0])) {
            // Used by the compose healthcheck, because the distroless image has no shell or wget.
            System.exit(healthcheck() ? 0 : 1);
        }
        if (args.length > 0 && "migrate".equals(args[0])) {
            runMode(args, "migrate");
            return;
        }
        if (args.length > 0 && "rekey".equals(args[0])) {
            runMode(args, "rekey");
            return;
        }
        SpringApplication.run(PulseApplication.class, args);
    }

    private static void runMode(String[] args, String mode) {
        // Migrate runs Flyway with the owner URL. Rekey re-seals secrets with the runtime URL. Both start
        // no web server and no workers, then exit.
        String[] withMode = Arrays.copyOf(args, args.length + 1);
        withMode[args.length] = "--pulse.mode=" + mode;
        ConfigurableApplicationContext context = new SpringApplication(PulseApplication.class)
                .run(withMode);
        context.close();
        System.exit(0);
    }

    private static boolean healthcheck() {
        try {
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:8082/actuator/health/readiness"))
                    .timeout(Duration.ofSeconds(3))
                    .GET()
                    .build();
            HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
            return response.statusCode() == 200;
        } catch (Exception e) {
            return false;
        }
    }
}
