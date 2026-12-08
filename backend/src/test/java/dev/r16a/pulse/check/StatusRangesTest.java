package dev.r16a.pulse.check;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StatusRangesTest {

    @Test
    void acceptsSingleCodesAndRangesTogether() {
        String expression = "200, 204, 300-399";
        assertTrue(StatusRanges.matches(expression, 200));
        assertTrue(StatusRanges.matches(expression, 204));
        assertTrue(StatusRanges.matches(expression, 350));
        assertFalse(StatusRanges.matches(expression, 205));
        assertFalse(StatusRanges.matches(expression, 500));
    }

    @Test
    void rejectsGarbageInsteadOfGuessing() {
        assertThrows(IllegalArgumentException.class, () -> StatusRanges.parse("two hundred"));
    }
}
