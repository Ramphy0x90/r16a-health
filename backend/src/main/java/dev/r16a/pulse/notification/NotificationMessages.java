package dev.r16a.pulse.notification;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

/** Builds the subject and body for each event. Bodies are plain text, and the sender escapes them. */
public final class NotificationMessages {

    public record Message(String subject, String text) {
    }

    private NotificationMessages() {
    }

    public static Message down(String name, String folderPath, String reason, Instant at, ZoneId zone, String link) {
        return new Message("[DOWN] " + name,
                name + " is down.\n"
                        + (folderPath.isEmpty() ? "" : "Folder: " + folderPath + "\n")
                        + "Reason: " + (reason == null ? "check failed" : reason) + "\n"
                        + "Checked at: " + MessageFormatter.time(at, zone) + "\n"
                        + "Open: " + link);
    }

    public static Message recovered(String name, String folderPath, Duration downtime, Instant at, ZoneId zone, String link) {
        return new Message("[UP] " + name,
                name + " recovered after " + MessageFormatter.duration(downtime) + " of downtime.\n"
                        + (folderPath.isEmpty() ? "" : "Folder: " + folderPath + "\n")
                        + "Recovered at: " + MessageFormatter.time(at, zone) + "\n"
                        + "Open: " + link);
    }

    public static Message degraded(String name, String folderPath, String reason, Instant at, ZoneId zone, String link) {
        return new Message("[DEGRADED] " + name,
                name + " is responding but a check is degraded.\n"
                        + (folderPath.isEmpty() ? "" : "Folder: " + folderPath + "\n")
                        + "Reason: " + (reason == null ? "slow response" : reason) + "\n"
                        + "Checked at: " + MessageFormatter.time(at, zone) + "\n"
                        + "Open: " + link);
    }

    public static Message stillDown(String name, Duration downFor, String link) {
        return new Message("[DOWN] " + name,
                name + " is still down after " + MessageFormatter.duration(downFor) + ".\n"
                        + "Open: " + link);
    }

    public static Message certificate(String name, String folderPath, long daysLeft, Instant expiresAt, ZoneId zone, String link) {
        return new Message("[TLS] " + name + " certificate expires in " + daysLeft + " days",
                "The certificate for " + name + " expires in " + daysLeft + " days.\n"
                        + (folderPath.isEmpty() ? "" : "Folder: " + folderPath + "\n")
                        + "Expires at: " + MessageFormatter.time(expiresAt, zone) + "\n"
                        + "Open: " + link);
    }

    public static Message test(String channelName) {
        return new Message("[TEST] Pulse channel " + channelName,
                "This is a test message from Pulse. The channel \"" + channelName + "\" can receive alerts.");
    }
}
