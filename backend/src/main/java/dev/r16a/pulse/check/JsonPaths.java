package dev.r16a.pulse.check;

import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

/**
 * A deliberately small JSONPath subset. It supports {@code $}, dotted names and array indexes, such as
 * {@code $.status} or {@code $.checks[0].state}. It avoids a parser dependency, and anything outside
 * the subset is rejected when the monitor is saved.
 */
public final class JsonPaths {

    private JsonPaths() {
    }

    public static void validate(String path) {
        parse(path);
    }

    /** Returns the node at the path, or null when the path does not exist in the document. */
    public static JsonNode select(JsonNode root, String path) {
        JsonNode node = root;
        for (Object step : parse(path)) {
            if (node == null) {
                return null;
            }
            if (step instanceof String name) {
                node = node.get(name);
            } else {
                int index = (Integer) step;
                node = node.isArray() && index < node.size() ? node.get(index) : null;
            }
        }
        return node;
    }

    private static List<Object> parse(String path) {
        if (path == null || !path.startsWith("$")) {
            throw new IllegalArgumentException("The JSON path must start with $, for example $.status.");
        }
        List<Object> steps = new ArrayList<>();
        int i = 1;
        while (i < path.length()) {
            char c = path.charAt(i);
            if (c == '.') {
                int start = ++i;
                while (i < path.length() && (Character.isLetterOrDigit(path.charAt(i)) || path.charAt(i) == '_' || path.charAt(i) == '-')) {
                    i++;
                }
                if (start == i) {
                    throw new IllegalArgumentException("The JSON path has an empty name after a dot.");
                }
                steps.add(path.substring(start, i));
            } else if (c == '[') {
                int close = path.indexOf(']', i);
                if (close < 0) {
                    throw new IllegalArgumentException("The JSON path has an unclosed bracket.");
                }
                try {
                    steps.add(Integer.parseInt(path.substring(i + 1, close).trim()));
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("Only numeric indexes are supported in the JSON path, for example $.items[0].");
                }
                i = close + 1;
            } else {
                throw new IllegalArgumentException("The JSON path supports only dotted names and [index] steps.");
            }
        }
        return steps;
    }
}
