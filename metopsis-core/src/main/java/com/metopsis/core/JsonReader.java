package com.metopsis.core;

import java.text.ParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the JSON that ffprobe writes, so that Metopsis needs no JSON library. Objects become maps, arrays become lists,
 * and every other value becomes its text.
 */
final class JsonReader {

    private static final char END = '\0';
    private static final String END_OF_BARE_VALUE = ",]} \t\r\n";
    private static final int UNICODE_DIGITS = 4;
    private static final int HEXADECIMAL = 16;

    private final String text;
    private int position;

    private JsonReader(String text) {
        this.text = text;
    }

    /**
     * Reads a text that holds one JSON object.
     *
     * @throws ParseException if it doesn't
     */
    static Map<String, Object> readObject(String text) throws ParseException {
        JsonReader reader = new JsonReader(text);
        reader.skipSpace();
        Map<String, Object> object = reader.object();
        reader.skipSpace();
        if (reader.position < text.length()) {
            throw reader.unexpected();
        }
        return object;
    }

    private Object value() throws ParseException {
        return switch (peek()) {
            case '{' -> object();
            case '[' -> array();
            case '"' -> string();
            default -> bareValue();
        };
    }

    private Map<String, Object> object() throws ParseException {
        Map<String, Object> object = new LinkedHashMap<>();
        expect('{');
        skipSpace();
        while (peek() != '}') {
            if (!object.isEmpty()) {
                expect(',');
                skipSpace();
            }
            String key = string();
            skipSpace();
            expect(':');
            skipSpace();
            object.put(key, value());
            skipSpace();
        }
        expect('}');
        return object;
    }

    private List<Object> array() throws ParseException {
        List<Object> array = new ArrayList<>();
        expect('[');
        skipSpace();
        while (peek() != ']') {
            if (!array.isEmpty()) {
                expect(',');
                skipSpace();
            }
            array.add(value());
            skipSpace();
        }
        expect(']');
        return array;
    }

    private String string() throws ParseException {
        StringBuilder string = new StringBuilder();
        expect('"');
        while (peek() != '"') {
            char next = next();
            string.append(next == '\\' ? escaped() : next);
        }
        expect('"');
        return string.toString();
    }

    private char escaped() throws ParseException {
        char next = next();
        return switch (next) {
            case '"', '\\', '/' -> next;
            case 'b' -> '\b';
            case 'f' -> '\f';
            case 'n' -> '\n';
            case 'r' -> '\r';
            case 't' -> '\t';
            case 'u' -> unicode();
            default -> throw unexpected();
        };
    }

    private char unicode() throws ParseException {
        int code = 0;
        for (int i = 0; i < UNICODE_DIGITS; i++) {
            int digit = Character.digit(next(), HEXADECIMAL);
            if (digit < 0) {
                throw unexpected();
            }
            code = code * HEXADECIMAL + digit;
        }
        return (char) code;
    }

    /** A number, {@code true}, {@code false} or {@code null}. */
    private String bareValue() throws ParseException {
        int start = position;
        while (position < text.length() && END_OF_BARE_VALUE.indexOf(text.charAt(position)) < 0) {
            position++;
        }
        if (position == start) {
            throw unexpected();
        }
        return text.substring(start, position);
    }

    private void skipSpace() {
        while (position < text.length() && Character.isWhitespace(text.charAt(position))) {
            position++;
        }
    }

    private void expect(char expected) throws ParseException {
        if (peek() != expected || next() != expected) {
            throw unexpected();
        }
    }

    private char peek() {
        return position < text.length() ? text.charAt(position) : END;
    }

    private char next() throws ParseException {
        if (position == text.length()) {
            throw unexpected();
        }
        return text.charAt(position++);
    }

    private ParseException unexpected() {
        String found = position < text.length() ? "Unexpected text" : "Unexpected end";
        return new ParseException(found + " at position " + position, position);
    }
}
