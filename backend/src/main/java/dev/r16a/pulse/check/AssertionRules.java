package dev.r16a.pulse.check;

import dev.r16a.pulse.monitor.MonitorSpecs.Assertions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;

/**
 * Pure assertion logic, kept apart from the HTTP client so every rule can be unit tested. Each
 * method answers whether one assertion holds. The failing assertion's code is what the state
 * machine and the message show, so the codes are part of the API.
 */
public final class AssertionRules {

    public static final String STATUS = "status";
    public static final String HEADER = "header";
    public static final String BODY_CONTAINS = "bodyContains";
    public static final String BODY_NOT_CONTAINS = "bodyNotContains";
    public static final String JSON_PATH = "jsonPath";
    public static final String MAX_RESPONSE_MS = "maxResponseMs";

    private AssertionRules() {
    }

    public static boolean headerHolds(Assertions a, String actualValue) {
        if (a.headerName() == null || a.headerName().isBlank()) {
            return true;
        }
        if (actualValue == null) {
            return false;
        }
        String expected = a.headerExpected() == null ? "" : a.headerExpected();
        if ("CONTAINS".equalsIgnoreCase(a.headerMode())) {
            return actualValue.contains(expected);
        }
        return actualValue.equals(expected);
    }

    public static boolean bodyContainsHolds(Assertions a, String body) {
        if (a.bodyContains() == null || a.bodyContains().isEmpty()) {
            return true;
        }
        return fold(body, a.caseSensitive()).contains(fold(a.bodyContains(), a.caseSensitive()));
    }

    public static boolean bodyNotContainsHolds(Assertions a, String body) {
        if (a.bodyNotContains() == null || a.bodyNotContains().isEmpty()) {
            return true;
        }
        return !fold(body, a.caseSensitive()).contains(fold(a.bodyNotContains(), a.caseSensitive()));
    }

    /** True when the JSON path selects a value whose text equals the expected value. A missing path fails. */
    public static boolean jsonPathHolds(ObjectMapper mapper, Assertions a, String body) {
        if (a.jsonPath() == null || a.jsonPath().isBlank()) {
            return true;
        }
        JsonNode root;
        try {
            root = mapper.readTree(body);
        } catch (RuntimeException e) {
            return false;
        }
        JsonNode node = JsonPaths.select(root, a.jsonPath());
        if (node == null) {
            return false;
        }
        String expected = a.jsonExpected() == null ? "" : a.jsonExpected();
        return textOf(node).equals(expected);
    }

    public static boolean latencyHolds(Assertions a, long latencyMs) {
        return a.maxResponseMs() == null || latencyMs <= a.maxResponseMs();
    }

    public static Optional<String> headerValue(java.util.Map<String, String> headers, String name) {
        return Optional.ofNullable(headers.get(name.toLowerCase(Locale.ROOT)));
    }

    static String textOf(JsonNode node) {
        if (node.isString()) {
            return node.asString();
        }
        return node.isNull() ? "null" : node.toString();
    }

    private static String fold(String value, boolean caseSensitive) {
        return caseSensitive ? value : value.toLowerCase(Locale.ROOT);
    }

    /** Decodes the body the way the checker reads it, so the snippet and the assertions see the same text. */
    public static String decode(byte[] bytes) {
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
