package com.metopsis.core;

/** The FFmpeg flags that Metopsis writes or rejects. For an output, the order here is the order of the arguments. */
enum Flag {
    HIDE_BANNER("-hide_banner"),
    NO_STATS("-nostats"),
    STATS("-stats"),
    LOG_LEVEL("-loglevel"),
    LOG_LEVEL_SHORT("-v"),
    PROGRESS("-progress"),
    REPLACE_OUTPUT("-y"),
    KEEP_OUTPUT("-n"),
    READ_STDIN("-stdin"),
    IGNORE_STDIN("-nostdin"),

    START("-ss"),
    INPUT("-i"),

    VERSION("-version"),
    PRINT_FORMAT("-print_format"),
    SHOW_FORMAT("-show_format"),
    SHOW_STREAMS("-show_streams"),
    SHOW_CHAPTERS("-show_chapters"),

    MAP("-map"),
    VIDEO_CODEC("-c:v"),
    CRF("-crf"),
    VIDEO_BITRATE("-b:v"),
    PRESET("-preset"),
    ENCODER_SPEED("-cpu-used"),
    PIXEL_FORMAT("-pix_fmt"),
    AUDIO_CODEC("-c:a"),
    AUDIO_BITRATE("-b:a"),
    AUDIO_CHANNELS("-ac"),
    AUDIO_SAMPLE_RATE("-ar"),
    SUBTITLE_CODEC("-c:s"),
    FORMAT("-f"),
    DURATION("-t");

    private final String text;

    Flag(String text) {
        this.text = text;
    }

    String text() {
        return text;
    }
}
