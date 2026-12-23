package com.metopsis.cli;

import static org.junit.jupiter.api.Assumptions.abort;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegFailedException;
import com.metopsis.core.FFmpegUnavailableException;
import com.metopsis.core.VideoCodec;
import com.metopsis.core.VideoEncoder;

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

    /** The encoder of the graphics card. Skips the test if there is none, because most computers can't have it. */
    public static VideoEncoder cardOrSkip(FFmpeg ffmpeg, VideoCodec codec) throws InterruptedException {
        try {
            return ffmpeg.graphicsCard(codec);
        } catch (FFmpegFailedException e) {
            return abort("needs a graphics card for " + codec + ": " + e.getMessage());
        }
    }
}
