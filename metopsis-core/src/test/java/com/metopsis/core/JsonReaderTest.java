package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.text.ParseException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class JsonReaderTest {

    @Test
    void readsNestedValues() throws ParseException {
        assertThat(JsonReader.readObject("""
                        { "a": {"b": [1, "two", {"c": []}, []]},
                          "d": {} , "e":-1.5e3,"f":true, "g" : null }
                        """))
                .isEqualTo(Map.of(
                        "a", Map.of("b", List.of("1", "two", Map.of("c", List.of()), List.of())),
                        "d", Map.of(),
                        "e", "-1.5e3",
                        "f", "true",
                        "g", "null"));
    }

    @Test
    void readsEscapedText() throws ParseException {
        assertThat(JsonReader.readObject("""
                        {"a\\"b": "\\\\ \\/ \\b\\f\\n\\r\\t \\u00e4 \\uD83D\\uDE00 ü 😀"}"""))
                .isEqualTo(Map.of("a\"b", "\\ / \b\f\n\r\t ä 😀 ü 😀"));
    }

    @Test
    void readsTheEmptyAnswerOfAFailedProbe() throws ParseException {
        assertThat(JsonReader.readObject("{\n\n}")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "", " ", "[]", "text", "{", "{\"a\"", "{\"a\":", "{\"a\":1", "{\"a\":1,", "{\"a\":1,}", "{\"a\" 1}",
                "{\"a\":}", "{\"a\":[1", "{\"a\":[1,]}", "{\"a\":[1 2]}", "{\"a\":\"b", "{\"a\":\"\\",
                "{\"a\":\"\\x\"}", "{\"a\":\"\\u12\"}", "{\"a\":\"\\u12g4\"}", "{\"a\":1}}", "{a:1}",
                "{\"a\":1 \"b\":2}"
            })
    void rejectsTextThatIsNotAnObject(String text) {
        assertThatExceptionOfType(ParseException.class).isThrownBy(() -> JsonReader.readObject(text));
    }
}
