package com.metopsis.core;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** A line of a playlist that has attributes, such as {@code #EXT-X-MEDIA:TYPE=AUDIO,NAME="English"}. */
final class HlsTag {

    static final String TRACK = "#EXT-X-MEDIA:";
    static final String VARIANT = "#EXT-X-STREAM-INF:";

    private static final Pattern ATTRIBUTE = Pattern.compile("([A-Z0-9-]+)=(\"[^\"]*\"|[^\",]*)");
    private static final String QUOTE = "\"";

    private final String tag;

    /** With quotes, in their order. */
    private final Map<String, String> attributes = new LinkedHashMap<>();

    HlsTag(String tag) {
        this.tag = tag;
    }

    /** Reads a line that starts with this tag. */
    static HlsTag read(String tag, String line) {
        HlsTag read = new HlsTag(tag);
        Matcher attribute = ATTRIBUTE.matcher(line.substring(tag.length()));
        while (attribute.find()) {
            read.attributes.put(attribute.group(1), attribute.group(2));
        }
        return read;
    }

    /** Without quotes. */
    Optional<String> get(String name) {
        return Optional.ofNullable(attributes.get(name)).map(value -> value.replace(QUOTE, ""));
    }

    /** Sets an attribute. One that is already there keeps its place. */
    HlsTag plain(String name, Object value) {
        attributes.put(name, value.toString());
        return this;
    }

    HlsTag quoted(String name, Object value) {
        return plain(name, QUOTE + value + QUOTE);
    }

    HlsTag without(String name) {
        attributes.remove(name);
        return this;
    }

    @Override
    public String toString() {
        return attributes.entrySet().stream()
                .map(attribute -> attribute.getKey() + "=" + attribute.getValue())
                .collect(Collectors.joining(",", tag, ""));
    }
}
