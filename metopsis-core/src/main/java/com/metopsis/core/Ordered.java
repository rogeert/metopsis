package com.metopsis.core;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Unmodifiable copies that keep the order of ffprobe's output, which {@link Map#copyOf} doesn't. */
final class Ordered {

    private Ordered() {}

    static Map<String, String> copyOf(Map<String, String> map) {
        Map<String, String> copy = new LinkedHashMap<>();
        // Rejects null, like Map.copyOf.
        map.forEach((key, value) -> copy.put(key.toString(), value.toString()));
        return Collections.unmodifiableMap(copy);
    }
}
