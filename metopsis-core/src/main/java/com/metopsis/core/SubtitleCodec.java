package com.metopsis.core;

import java.util.Optional;

/**
 * Subtitle formats.
 *
 * <p>A minor version may add constants, so a {@code switch} needs a {@code default}.
 */
public enum SubtitleCodec {
    /** Plain text with times, as in {@code .srt} files. */
    SUBRIP("srt", "subrip"),
    /** Styled text, as in {@code .ass} files. */
    ASS("ass", "ass"),
    /** The format of web browsers. */
    WEBVTT("webvtt", "webvtt"),
    /** The text format of MP4 and MOV. */
    MOV_TEXT("mov_text", "mov_text"),
    /** Pictures, as on DVDs. Can only be copied. */
    DVD(null, "dvd_subtitle"),
    /** Pictures, as on Blu-ray discs. Can only be copied. */
    PGS(null, "hdmv_pgs_subtitle");

    private final String encoder;
    private final String ffprobeName;

    SubtitleCodec(String encoder, String ffprobeName) {
        this.encoder = encoder;
        this.ffprobeName = ffprobeName;
    }

    /** What ffprobe calls this codec, which can differ from the encoder. */
    String ffprobeName() {
        return ffprobeName;
    }

    /** Empty for formats that can only be copied. */
    Optional<String> encoder() {
        return Optional.ofNullable(encoder);
    }
}
