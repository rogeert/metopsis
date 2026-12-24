package com.metopsis.core;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** Reads the tags that Metopsis has methods for. */
final class Tags {

    private static final String LANGUAGE = "language";
    private static final String TITLE = "title";
    static final String UNDEFINED_LANGUAGE = "und";

    private Tags() {}

    static Optional<String> language(Map<String, String> tags) {
        return find(tags, LANGUAGE).filter(language -> !language.equalsIgnoreCase(UNDEFINED_LANGUAGE));
    }

    static Optional<String> title(Map<String, String> tags) {
        return find(tags, TITLE);
    }

    /** With these instead of what is there; null for no change. */
    static Map<String, String> with(Map<String, String> tags, String language, String title) {
        Map<String, String> changed = new LinkedHashMap<>(tags);
        set(changed, LANGUAGE, language);
        set(changed, TITLE, title);
        return changed;
    }

    private static void set(Map<String, String> tags, String name, String value) {
        if (value != null) {
            tags.keySet().removeIf(name::equalsIgnoreCase);
            tags.put(name, value);
        }
    }

    /** Formats differ in the letter case of their tags. */
    private static Optional<String> find(Map<String, String> tags, String name) {
        return tags.entrySet().stream()
                .filter(tag -> tag.getKey().equalsIgnoreCase(name))
                .map(Map.Entry::getValue)
                .filter(value -> !value.isBlank())
                .findFirst();
    }
}
