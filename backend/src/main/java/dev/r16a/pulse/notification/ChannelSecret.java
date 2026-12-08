package dev.r16a.pulse.notification;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * Channel details that are sealed at rest. Telegram uses botToken and chatId, email uses recipients.
 * The string form never shows any of them.
 */
public record ChannelSecret(String botToken, String chatId, List<String> recipients) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Override
    public String toString() {
        return "ChannelSecret[botToken=[redacted], chatId=[redacted], recipients=" + (recipients == null ? 0 : recipients.size()) + "]";
    }
}
