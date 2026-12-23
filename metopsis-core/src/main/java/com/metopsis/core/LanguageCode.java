package com.metopsis.core;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** A language in the form that HLS asks for, which is BCP 47: the shortest code there is, such as {@code en}. */
record LanguageCode(String code) {

    private static final Pattern WELL_FORMED = Pattern.compile("[A-Za-z]{2,3}(-[A-Za-z0-9]{1,8})*");
    private static final String PART_SEPARATOR = "-";

    /** Films use codes with three letters. */
    private static final Map<String, String> SHORT_CODES = Arrays.stream(Locale.getISOLanguages())
            .collect(Collectors.toMap(code -> Locale.of(code).getISO3Language(), Function.identity(), (a, b) -> a));

    /** Twenty languages have a second code, from their English name, which Java doesn't know. */
    private static final Map<String, String> ENGLISH_CODES = Map.ofEntries(
            Map.entry("alb", "sq"), Map.entry("arm", "hy"), Map.entry("baq", "eu"), Map.entry("bur", "my"),
            Map.entry("chi", "zh"), Map.entry("cze", "cs"), Map.entry("dut", "nl"), Map.entry("fre", "fr"),
            Map.entry("geo", "ka"), Map.entry("ger", "de"), Map.entry("gre", "el"), Map.entry("ice", "is"),
            Map.entry("mac", "mk"), Map.entry("mao", "mi"), Map.entry("may", "ms"), Map.entry("per", "fa"),
            Map.entry("rum", "ro"), Map.entry("slo", "sk"), Map.entry("tib", "bo"), Map.entry("wel", "cy"));

    /** Java still lists the codes that these languages had before 1989. */
    private static final Map<String, String> NEW_CODES = Map.of("iw", "he", "in", "id", "ji", "yi");

    /** Reads what a film says; empty if that is no language code. */
    static Optional<LanguageCode> of(String stated) {
        if (!WELL_FORMED.matcher(stated).matches()) {
            return Optional.empty();
        }
        String[] parts = stated.split(PART_SEPARATOR, 2);
        String language = parts[0].toLowerCase(Locale.ROOT);
        String shortest = ENGLISH_CODES.getOrDefault(language, SHORT_CODES.getOrDefault(language, language));
        String current = NEW_CODES.getOrDefault(shortest, shortest);
        return Optional.of(new LanguageCode(parts.length == 1 ? current : current + PART_SEPARATOR + parts[1]));
    }

    /** For people, such as {@code English}; the code itself if Java doesn't know the language. */
    String englishName() {
        return Locale.forLanguageTag(code).getDisplayName(Locale.ENGLISH);
    }
}
