package com.metopsis.core;

import java.util.Map;
import java.util.Optional;

/** Reads the tags that Metopsis has methods for. */
final class Tags {

    private static final String LANGUAGE = "language";
    private static final String TITLE = "title";
    private static final String UNDEFINED_LANGUAGE = "und";

    private Tags() {}

    static Optional<String> language(Map<String, String> tags) {
        return find(tags, LANGUAGE).filter(language -> !language.equalsIgnoreCase(UNDEFINED_LANGUAGE));
    }

    static Optional<String> title(Map<String, String> tags) {
        return find(tags, TITLE);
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
