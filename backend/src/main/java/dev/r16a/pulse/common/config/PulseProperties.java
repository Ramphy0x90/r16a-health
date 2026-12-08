package dev.r16a.pulse.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.Locale;

/**
 * Settings bound from PULSE_* environment variables. Binding does not validate anything, because
 * migrate mode runs with the owner URL alone. Serving mode checks every value in
 * {@link PulseConfigValidator} before the application starts.
 */
@ConfigurationProperties(prefix = "pulse")
public record PulseProperties(
        String publicUrl,
        String encryptionKey,
        String encryptionKeyPrevious,
        String databaseUrl,
        String migrateDatabaseUrl,
        String resendApiKey,
        String mailFrom,
        @DefaultValue("false") boolean registrationEnabled,
        @DefaultValue("false") boolean allowPrivateTargets,
        @DefaultValue("false") boolean devInsecureCookie,
        @DefaultValue("30") int minIntervalSeconds,
        @DefaultValue("200") int maxConcurrentChecks,
        @DefaultValue("30") int rawRetentionDays,
        @DefaultValue("400") int rollupRetentionDays,
        @DefaultValue("") String trustedProxyCidrs,
        @DefaultValue("true") boolean workersEnabled,
        @DefaultValue("") String allowedOrigins
) {

    public boolean publicUrlIsHttps() {
        return publicUrl != null && publicUrl.toLowerCase(Locale.ROOT).startsWith("https://");
    }
}
