package com.metopsis.core;

import java.util.Optional;

/** Subtitle formats. */
public enum SubtitleCodec {
    /** Plain text with times, as in {@code .srt} files. */
    SUBRIP("srt"),
    /** Styled text, as in {@code .ass} files. */
    ASS("ass"),
    /** The format of web browsers. */
    WEBVTT("webvtt"),
    /** The text format of MP4 and MOV. */
    MOV_TEXT("mov_text"),
    /** Pictures, as on DVDs. Can only be copied. */
    DVD(null),
    /** Pictures, as on Blu-ray discs. Can only be copied. */
    PGS(null);

    private final String encoder;

    SubtitleCodec(String encoder) {
        this.encoder = encoder;
    }

    /** Empty for formats that can only be copied. */
    Optional<String> encoder() {
        return Optional.ofNullable(encoder);
    }
}
