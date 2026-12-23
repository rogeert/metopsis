package com.metopsis.core;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

/** The kinds of streams in a media file. */
public enum StreamType {
    /** Moving pictures, and also cover art. */
    VIDEO("v"),
    /** Sound. */
    AUDIO("a"),
    /** Subtitles. */
    SUBTITLE("s"),
    /** Other data, such as time codes. */
    DATA("d"),
    /** Attached files, such as fonts. */
    ATTACHMENT("t");

    private final String specifier;

    StreamType(String specifier) {
        this.specifier = specifier;
    }

    /** The type with this name in ffprobe's output; empty for a new one. */
    static Optional<StreamType> ofFfprobeName(String name) {
        return Arrays.stream(values()).filter(type -> type.ffprobeName().equals(name)).findFirst();
    }

    private String ffprobeName() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The letter that selects this type in a stream map. */
    String specifier() {
        return specifier;
    }
}
