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

    static LogLevel ofFfmpegName(String name) {
        return valueOf(name.toUpperCase(Locale.ROOT));
    }

    boolean isAtLeastAsSevereAs(LogLevel other) {
        return compareTo(other) <= 0;
    }

    LogLine.Level shown() {
        if (isAtLeastAsSevereAs(ERROR)) {
            return LogLine.Level.ERROR;
        }
        return this == WARNING ? LogLine.Level.WARNING : LogLine.Level.INFO;
    }

    /** The value for {@link Flag#LOG_LEVEL}. */
    String argument() {
        return WITH_LEVEL_PREFIX + ffmpegName();
    }
}
