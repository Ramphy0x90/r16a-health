package dev.r16a.pulse.notification;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MessageFormatterTest {

    @Test
    void escapesEveryCharacterTelegramHtmlModeReads() {
        assertEquals("&lt;b&gt;&amp; &quot;x&quot;", MessageFormatter.escape("<b>& \"x\""));
    }

    @Test
    void durationsReadLikeTheDashboard() {
        assertEquals("45 s", MessageFormatter.duration(Duration.ofSeconds(45)));
        assertEquals("4 min", MessageFormatter.duration(Duration.ofMinutes(4)));
        assertEquals("3 h 12 min", MessageFormatter.duration(Duration.ofMinutes(192)));
    }
}
