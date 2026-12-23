package com.metopsis.spring;

import static org.junit.jupiter.api.Assumptions.abort;

import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegCommand;
import com.metopsis.core.FFmpegUnavailableException;
import java.nio.file.Path;

/** The FFmpeg on this computer, and films for it to make. */
final class InstalledFFmpeg {

    private InstalledFFmpeg() {}

    /** Skips the tests without FFmpeg, or fails them with {@code -Dmetopsis.requireFFmpeg=true}. */
    static void require() {
        try {
            FFmpeg.find();
        } catch (FFmpegUnavailableException e) {
            if (Boolean.getBoolean("metopsis.requireFFmpeg")) {
                throw e;
            }
            abort("needs FFmpeg: " + e.getMessage());
        }
    }

    static FFmpegCommand quick(Path target) {
        return FFmpegCommand.raw(
                "-f", "lavfi", "-i", "testsrc2=size=128x72:rate=25:duration=1",
                "-f", "lavfi", "-i", "sine=duration=1", "-c:v", "mpeg2video", "-c:a", "mp2", target.toString());
    }

    /** Takes as long as playing it, which is longer than any test. */
    static FFmpegCommand slow(Path target) {
        return FFmpegCommand.raw(
                "-re", "-f", "lavfi", "-i", "testsrc2=size=128x72:rate=25:duration=600",
                "-c:v", "mpeg2video", target.toString());
    }
}
