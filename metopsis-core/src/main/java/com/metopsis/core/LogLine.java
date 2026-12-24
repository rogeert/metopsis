package com.metopsis.core;

import java.time.Instant;
import java.util.Objects;

/**
 * A line of FFmpeg's log.
 *
 * @param number counts from 1 in each run. A gap means that lines were left out
 * @param time when the line was read
 * @param level how serious it is
 * @param text the line without its level, at most about 1000 characters
 */
public record LogLine(long number, Instant time, Level level, String text) {

    /**
     * How serious a line is.
     *
     * <p>A minor version may add constants, so a {@code switch} needs a {@code default}.
     */
    public enum Level {
        ERROR,
        WARNING,
        INFO
    }

    public LogLine {
        Objects.requireNonNull(time, "time");
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(text, "text");
    }

    /** Such as {@code 2026-12-24T10:15:30.123Z ERROR No such file or directory}. */
    @Override
    public String toString() {
        return time + " " + level + " " + text;
    }
}
