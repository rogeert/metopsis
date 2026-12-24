package com.metopsis.core;

/**
 * File formats.
 *
 * <p>A minor version may add constants, so a {@code switch} needs a {@code default}.
 */
public enum Container {
    /** Plays almost everywhere. */
    MP4("mp4"),
    /** QuickTime. */
    MOV("mov"),
    /** MKV: takes nearly every codec. */
    MATROSKA("matroska"),
    /** For browsers, with VP8, VP9 or AV1 video. */
    WEBM("webm"),
    /** For broadcasting and streaming. */
    MPEG_TS("mpegts"),
    /** MP3 audio. */
    MP3("mp3"),
    /** FLAC audio. */
    FLAC("flac"),
    /** Uncompressed audio. */
    WAV("wav"),
    /** Vorbis and Opus audio. */
    OGG("ogg");

    private final String ffmpegName;

    Container(String ffmpegName) {
        this.ffmpegName = ffmpegName;
    }

    String ffmpegName() {
        return ffmpegName;
    }
}
