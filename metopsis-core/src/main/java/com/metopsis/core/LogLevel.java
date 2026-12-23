package com.metopsis.core;

import java.util.Locale;

/** FFmpeg's log levels, from least to most output. */
enum LogLevel {
    QUIET,
    PANIC,
    FATAL,
    ERROR,
    WARNING,
    INFO,
    VERBOSE,
    DEBUG,
    TRACE;

    /** Makes FFmpeg start each line with its level. */
    private static final String WITH_LEVEL_PREFIX = "level+";

    String ffmpegName() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The value for {@link Flag#LOG_LEVEL}. */
    String argument() {
        return WITH_LEVEL_PREFIX + ffmpegName();
    }
}
