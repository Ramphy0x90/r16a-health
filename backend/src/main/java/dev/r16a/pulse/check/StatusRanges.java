package dev.r16a.pulse.check;

import java.util.ArrayList;
import java.util.List;

/**
 * Parses the expected status field, for example {@code 200-299}, {@code 403} or {@code 401,403}.
 * Codes must be 100 to 599. A range whose start is above its end is rejected rather than silently
 * matching nothing.
 */
public final class StatusRanges {

    public record Range(int low, int high) {
        public boolean contains(int code) {
            return code >= low && code <= high;
        }
    }

    private StatusRanges() {
    }

    public static List<Range> parse(String expression) {
        if (expression == null || expression.isBlank()) {
            throw new IllegalArgumentException("Enter the expected status, for example 200-299.");
        }
        List<Range> out = new ArrayList<>();
        for (String raw : expression.split(",")) {
            String part = raw.trim();
            if (part.isEmpty()) {
                throw new IllegalArgumentException("The expected status has an empty entry. Example: 200-299,301.");
            }
            int dash = part.indexOf('-');
            try {
                int low = Integer.parseInt(dash < 0 ? part : part.substring(0, dash).trim());
                int high = dash < 0 ? low : Integer.parseInt(part.substring(dash + 1).trim());
                if (low < 100 || high > 599 || low > high) {
                    throw new IllegalArgumentException("Status codes must be between 100 and 599, and ranges must go low to high.");
                }
                out.add(new Range(low, high));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("The expected status must be numbers or ranges such as 200-299 or 401,403.");
            }
        }
        return out;
    }

    public static boolean matches(String expression, int code) {
        for (Range range : parse(expression)) {
            if (range.contains(code)) {
                return true;
            }
        }
        return false;
    }
}
