package com.metopsis.core;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Set;
import java.util.stream.Collectors;

/** One object of ffprobe's JSON. A value that is missing or has an unexpected form is empty, never an error. */
record ProbeValues(Map<String, Object> values) {

    private static final String FRACTION_BAR = "/";
    private static final int NANOSECOND_DIGITS = 9;

    ProbeValues object(ProbeKey key) {
        return of(values.get(key.text()));
    }

    /** The objects in a list; empty if there is no list. */
    List<ProbeValues> objects(ProbeKey key) {
        return values.get(key.text()) instanceof List<?> list
                ? list.stream().map(ProbeValues::of).toList()
                : List.of();
    }

    private static ProbeValues of(Object value) {
        Map<String, Object> copy = new LinkedHashMap<>();
        if (value instanceof Map<?, ?> map) {
            map.forEach((key, element) -> copy.put(key.toString(), element));
        }
        return new ProbeValues(copy);
    }

    Optional<String> text(ProbeKey key) {
        return text(key.text());
    }

    Optional<String> text(String key) {
        return values.get(key) instanceof String text ? Optional.of(text) : Optional.empty();
    }

    OptionalInt integer(ProbeKey key) {
        try {
            return OptionalInt.of(Integer.parseInt(text(key).orElse("")));
        } catch (NumberFormatException e) {
            return OptionalInt.empty();
        }
    }

    OptionalLong number(ProbeKey key) {
        try {
            return OptionalLong.of(Long.parseLong(text(key).orElse("")));
        } catch (NumberFormatException e) {
            return OptionalLong.empty();
        }
    }

    Optional<Duration> seconds(ProbeKey key) {
        try {
            BigDecimal nanos = new BigDecimal(text(key).orElse("")).movePointRight(NANOSECOND_DIGITS);
            return Optional.of(
                    Duration.ofNanos(nanos.setScale(0, RoundingMode.DOWN).longValueExact()));
        } catch (ArithmeticException | NumberFormatException e) {
            return Optional.empty();
        }
    }

    /** A value such as {@code 30000/1001}. {@code 0/0} means unknown. */
    OptionalDouble fraction(ProbeKey key) {
        String[] parts = text(key).orElse("").split(FRACTION_BAR);
        if (parts.length != 2) {
            return OptionalDouble.empty();
        }
        try {
            double result = Double.parseDouble(parts[0]) / Double.parseDouble(parts[1]);
            return Double.isFinite(result) && result > 0 ? OptionalDouble.of(result) : OptionalDouble.empty();
        } catch (NumberFormatException e) {
            return OptionalDouble.empty();
        }
    }

    /** All plain values. */
    Map<String, String> texts() {
        return textsExcept(Set.of());
    }

    /** All plain values, without those under the given keys. */
    Map<String, String> textsExcept(Set<ProbeKey> keys) {
        Set<String> excluded = keys.stream().map(ProbeKey::text).collect(Collectors.toSet());
        Map<String, String> texts = new LinkedHashMap<>();
        values.forEach((key, value) -> {
            if (value instanceof String text && !excluded.contains(key)) {
                texts.put(key, text);
            }
        });
        return texts;
    }
}
