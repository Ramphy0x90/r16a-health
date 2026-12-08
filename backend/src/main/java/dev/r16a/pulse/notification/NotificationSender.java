package dev.r16a.pulse.notification;

import dev.r16a.pulse.common.config.PulseProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Outbound messages to Telegram and Resend. Failures carry a message that never includes the bot
 * token, the API key, or a recipient address, because exception text is written to the delivery log.
 */
@Component
public class NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(NotificationSender.class);
    private static final String TELEGRAM = "https://api.telegram.org/bot";
    private static final String RESEND = "https://api.resend.com/emails";

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private final ObjectMapper mapper;
    private final PulseProperties properties;
    private final boolean devLog;

    public NotificationSender(ObjectMapper mapper, PulseProperties properties, Environment environment) {
        this.mapper = mapper;
        this.properties = properties;
        this.devLog = environment.acceptsProfiles(Profiles.of("dev"));
    }

    /** True when email can be sent, either through Resend or through the dev log sender. */
    public boolean emailAvailable() {
        return hasResend() || devLog;
    }

    public void telegram(String botToken, String chatId, String html) {
        String body = mapper.writeValueAsString(Map.of(
                "chat_id", chatId,
                "text", html,
                "parse_mode", "HTML",
                "disable_web_page_preview", true));
        HttpRequest request = HttpRequest.newBuilder(URI.create(TELEGRAM + botToken + "/sendMessage"))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        int status = send(request, "Telegram");
        if (status != 200) {
            throw new SendFailure("Telegram rejected the message with HTTP " + status + ".");
        }
    }

    public void email(List<String> recipients, String subject, String text) {
        if (!hasResend()) {
            if (devLog) {
                // Dev only. The subject is logged, and the recipients and body are not.
                log.info("dev email sender, {} recipient(s), subject={}", recipients.size(), subject);
                return;
            }
            throw new SendFailure("Email is not configured on this server.");
        }
        String body = mapper.writeValueAsString(Map.of(
                "from", properties.mailFrom(),
                "to", recipients,
                "subject", subject,
                "text", text,
                "html", "<p>" + MessageFormatter.escape(text).replace("\n", "</p><p>") + "</p>"));
        HttpRequest request = HttpRequest.newBuilder(URI.create(RESEND))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + properties.resendApiKey())
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        int status = send(request, "Resend");
        if (status < 200 || status > 299) {
            throw new SendFailure("Resend rejected the message with HTTP " + status + ".");
        }
    }

    private int send(HttpRequest request, String service) {
        try {
            HttpResponse<Void> response = http.send(request, HttpResponse.BodyHandlers.discarding());
            return response.statusCode();
        } catch (IOException e) {
            throw new SendFailure(service + " could not be reached.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SendFailure(service + " request was interrupted.");
        }
    }

    private boolean hasResend() {
        return properties.resendApiKey() != null && !properties.resendApiKey().isBlank();
    }

    /** A delivery failure with a message that is safe to store and show. */
    public static class SendFailure extends RuntimeException {
        public SendFailure(String message) {
            super(message);
        }
    }
}
