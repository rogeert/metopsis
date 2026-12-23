package com.metopsis.cli;

import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegCommand;
import java.nio.file.Path;

/** Makes small films for tests. */
public final class TestMedia {

    private TestMedia() {}

    /** A film with a picture and a tone. */
    public static Path film(FFmpeg ffmpeg, Path file, String size, int seconds) throws InterruptedException {
        ffmpeg.run(FFmpegCommand.raw(
                "-f", "lavfi", "-i", "testsrc2=s=" + size + ":r=25:d=" + seconds,
                "-f", "lavfi", "-i", "sine=d=" + seconds,
                "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p", "-c:a", "aac", file.toString()));
        return file;
    }

    /** Options that make a job take so long that a test can stop it. */
    public static String[] slowOptions() {
        return new String[] {"-vf", "realtime=speed=0.5", "-c:v", "libx264", "-preset", "ultrafast", "-c:a", "aac"};
    }
}
