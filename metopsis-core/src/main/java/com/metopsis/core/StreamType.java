package com.metopsis.core;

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

    /** The letter that selects this type in a stream map. */
    String specifier() {
        return specifier;
    }
}
