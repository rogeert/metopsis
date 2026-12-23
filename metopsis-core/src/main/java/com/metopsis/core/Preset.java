package com.metopsis.core;

import java.util.Locale;

/** How long the encoder may take to make the file smaller. Slower presets give smaller files at the same quality. */
public enum Preset {
    /** The fastest, with the largest files. */
    ULTRAFAST,
    /** Faster than {@link #VERYFAST}. */
    SUPERFAST,
    /** Faster than {@link #FASTER}. */
    VERYFAST,
    /** Faster than {@link #FAST}. */
    FASTER,
    /** Slightly faster than the default. */
    FAST,
    /** The default. */
    MEDIUM,
    /** Slower than the default, with smaller files. */
    SLOW,
    /** Slower than {@link #SLOW}. */
    SLOWER,
    /** The slowest, with the smallest files. */
    VERYSLOW;

    static Preset named(String ffmpegName) {
        return valueOf(ffmpegName.toUpperCase(Locale.ROOT));
    }

    String ffmpegName() {
        return name().toLowerCase(Locale.ROOT);
    }
}
