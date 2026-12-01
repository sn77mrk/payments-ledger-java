package pl.sn77mrk.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class JsonTest {

    @Test
    void parsesStringsAndNumbers() {
        Map<String, String> m = Json.parseFlatObject(" { \"a\" : \"x y\", \"n\": 12.50 , \"b\":true } ");
        assertEquals("x y", m.get("a"));
        assertEquals("12.50", m.get("n"));
        assertEquals("true", m.get("b"));
    }

    @Test
    void parsesEscapes() {
        assertEquals("a\"b\\c\nd\u00e9", Json.parseFlatObject("{\"k\":\"a\\\"b\\\\c\\nd\\u00e9\"}").get("k"));
    }

    @Test
    void emptyObject() {
        assertTrue(Json.parseFlatObject("{}").isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "[]", "{", "{\"a\"}", "{\"a\":}", "{\"a\":1,}", "{\"a\":1} x", "{\"a\":null}", "{\"a\":{\"b\":1}}", "{\"a\":\"\\q\"}"})
    void rejectsMalformedInput(String bad) {
        assertThrows(Json.JsonException.class, () -> Json.parseFlatObject(bad));
    }

    @Test
    void writeEscapesAndRoundTrips() {
        Map<String, Object> in = new LinkedHashMap<>();
        in.put("quote", "he said \"hi\"\n");
        in.put("n", 3);
        String text = Json.write(in);
        assertEquals("{\"quote\":\"he said \\\"hi\\\"\\n\",\"n\":3}", text);
        Map<String, String> back = Json.parseFlatObject(text);
        assertEquals("he said \"hi\"\n", back.get("quote"));
        assertEquals("3", back.get("n"));
    }
}
