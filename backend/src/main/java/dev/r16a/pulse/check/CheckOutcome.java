package dev.r16a.pulse.check;

import java.time.Instant;

/**
 * Result of one check. {@code bodySnippet} is filled only for failures, and holds at most the first
 * kilobyte of the response, so a failing check can be debugged without storing whole responses.
 */
public record CheckOutcome(
        Status status,
        Integer statusCode,
        Integer latencyMs,
        String failedAssertion,
        String error,
        String bodySnippet,
        Instant tlsExpiresAt,
        String tlsFingerprint) {

    public enum Status { UP, DEGRADED, DOWN }

    public static CheckOutcome down(String error, Integer latencyMs) {
        return new CheckOutcome(Status.DOWN, null, latencyMs, null, truncate(error, 300), null, null, null);
    }

    public static CheckOutcome assertion(String failed, Integer statusCode, Integer latencyMs, String snippet) {
        return new CheckOutcome(Status.DOWN, statusCode, latencyMs, failed, null, truncate(snippet, 1024), null, null);
    }

    static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
