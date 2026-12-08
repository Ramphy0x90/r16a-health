package dev.r16a.pulse.check;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNull;

class JsonPathsTest {

    @Test
    void selectsNestedValuesAndReturnsNullForMissingOnes() {
        JsonNode root = JsonMapper.builder().build()
                .readTree("{\"data\":{\"items\":[{\"status\":\"ok\"}]}}");
        assertEquals("ok", JsonPaths.select(root, "$.data.items[0].status").asString());
        assertNull(JsonPaths.select(root, "$.data.missing"));
    }

    @Test
    void refusesPathsOutsideTheSimpleSubset() {
        assertThrows(IllegalArgumentException.class, () -> JsonPaths.validate("$..[?(@.x)]"));
    }
}
