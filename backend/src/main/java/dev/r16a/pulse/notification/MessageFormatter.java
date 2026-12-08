package dev.r16a.pulse.notification;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.Locale;

/**
 * Plain text messages and their HTML escaping. Every dynamic value goes through {@link #escape}
 * before it reaches Telegram's HTML parse mode, so a monitor name cannot inject markup.
 */
public final class MessageFormatter {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private MessageFormatter() {
    }

    public static String escape(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(value.length());
        for (char c : value.toCharArray()) {
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }

    public static String time(Instant instant, ZoneId zone) {
        String abbreviation = zone.getDisplayName(TextStyle.SHORT, Locale.ENGLISH);
        return instant.atZone(zone).format(TIME) + " " + abbreviation;
    }

    /** "3 h 12 min", "4 min" or "45 s", the same shape the dashboard uses. */
    public static String duration(Duration duration) {
        long seconds = Math.max(0, duration.getSeconds());
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;
        if (hours > 0) {
            return hours + " h " + minutes + " min";
        }
        if (minutes > 0) {
            return minutes + " min";
        }
        return seconds + " s";
    }
}
