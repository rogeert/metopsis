package com.metopsis.cli;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegUnavailableException;

/** The FFmpeg on the PATH, for tests that need a real one. */
public final class InstalledFFmpeg {

    private static final String REQUIRED = "metopsis.requireFFmpeg";

    private InstalledFFmpeg() {}

    /** Skips the test if there is none, unless the build demands it. */
    public static FFmpeg orSkip() {
        try {
            return FFmpeg.find();
        } catch (FFmpegUnavailableException e) {
            if (Boolean.getBoolean(REQUIRED)) {
                throw e;
            }
            assumeTrue(false, "FFmpeg isn't installed.");
            throw e;
        }
    }
}
