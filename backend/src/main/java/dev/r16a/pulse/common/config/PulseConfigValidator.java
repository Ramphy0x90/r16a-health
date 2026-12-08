package dev.r16a.pulse.common.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Base64;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Refuses to start the server when a required setting is missing, a placeholder, weak, or
 * contradictory. Messages name the variable and never echo its value.
 */
@Component
@ConditionalOnProperty(name = "pulse.mode", havingValue = "serve", matchIfMissing = true)
public class PulseConfigValidator {

    private static final Set<String> PLACEHOLDERS = Set.of("change_me", "changeme", "replace_me", "todo", "secret");

    public PulseConfigValidator(PulseProperties p) {
        requireUrl("PULSE_PUBLIC_URL", p.publicUrl());
        if (p.devInsecureCookie() && p.publicUrlIsHttps()) {
            throw new IllegalStateException("PULSE_DEV_INSECURE_COOKIE cannot be enabled when PULSE_PUBLIC_URL is https");
        }
        requireKey("PULSE_ENCRYPTION_KEY", p.encryptionKey());
        if (p.encryptionKeyPrevious() != null && !p.encryptionKeyPrevious().isBlank()) {
            requireKey("PULSE_ENCRYPTION_KEY_PREVIOUS", p.encryptionKeyPrevious());
        }
        if (p.databaseUrl() == null || p.databaseUrl().isBlank()) {
            throw new IllegalStateException("PULSE_DATABASE_URL is required");
        }
        if (p.resendApiKey() != null && !p.resendApiKey().isBlank()) {
            requireNotPlaceholder("PULSE_RESEND_API_KEY", p.resendApiKey());
            if (p.mailFrom() == null || p.mailFrom().isBlank()) {
                throw new IllegalStateException("PULSE_MAIL_FROM is required when PULSE_RESEND_API_KEY is set");
            }
        }
        if (p.minIntervalSeconds() < 30) {
            throw new IllegalStateException("PULSE_MIN_INTERVAL_SECONDS must be at least 30");
        }
        if (p.maxConcurrentChecks() < 1 || p.maxConcurrentChecks() > 2000) {
            throw new IllegalStateException("PULSE_MAX_CONCURRENT_CHECKS must be between 1 and 2000");
        }
        if (p.rawRetentionDays() < 1 || p.rollupRetentionDays() < p.rawRetentionDays()) {
            throw new IllegalStateException("PULSE_ROLLUP_RETENTION_DAYS must be at least PULSE_RAW_RETENTION_DAYS");
        }
    }

    private static void requireUrl(String name, String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " is required");
        }
        if (!value.startsWith("https://") && !value.startsWith("http://")) {
            throw new IllegalStateException(name + " must start with http:// or https://");
        }
    }

    private static void requireKey(String name, String base64Key) {
        if (base64Key == null || base64Key.isBlank()) {
            throw new IllegalStateException(name + " is required");
        }
        requireNotPlaceholder(name, base64Key);
        byte[] raw;
        try {
            raw = Base64.getDecoder().decode(base64Key.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(name + " must be base64");
        }
        if (raw.length != 32) {
            throw new IllegalStateException(name + " must decode to exactly 32 bytes");
        }
        Set<Byte> distinct = new HashSet<>();
        for (byte b : raw) {
            distinct.add(b);
        }
        if (distinct.size() < 12) {
            throw new IllegalStateException(name + " is too repetitive, generate it with openssl rand -base64 32");
        }
    }

    private static void requireNotPlaceholder(String name, String value) {
        String lower = value.toLowerCase(Locale.ROOT);
        if (PLACEHOLDERS.contains(lower) || lower.contains("change_me") || lower.contains("changeme")) {
            throw new IllegalStateException(name + " still holds a placeholder value");
        }
    }
}
