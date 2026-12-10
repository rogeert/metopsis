package com.metopsis.server;

import com.metopsis.core.FFmpegBinary;
import com.metopsis.core.MetopsisException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Shared by the server tests, which need FFmpeg (the context fails fast without it). */
public final class TestSupport {

  private TestSupport() {}

  /** For {@code @EnabledIf}: the server tests skip themselves when FFmpeg is not installed. */
  public static boolean ffmpegAvailable() {
    try {
      FFmpegBinary.locate();
      return true;
    } catch (MetopsisException e) {
      return false;
    }
  }

  public static Path tempDirectory() {
    try {
      return Files.createTempDirectory("metopsis-server-");
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** A one-job file: one second of lavfi video encoded to {@code out/<name>.mp4}. */
  public static String encodeJob(String group, String name) {
    return """
        apiVersion: metopsis/v1
        kind: JobBatch
        group: %s
        jobs:
          - id: %s
            retry: { attempts: 1 }
            task:
              type: ffmpeg
              args: [-f, lavfi, -i, "testsrc2=size=320x240:rate=25:duration=1", -c:v, libx264, -preset, ultrafast, -y, "out/%s.mp4"]
              createDirectories: [out]
              mediaDuration: 1s
        """.formatted(group, name, name);
  }

  /** A job that runs until cancelled: real-time lavfi source to the null muxer. */
  public static String endlessJob(String group) {
    return """
        apiVersion: metopsis/v1
        kind: JobBatch
        group: %s
        jobs:
          - id: endless
            retry: { attempts: 1 }
            task:
              type: ffmpeg
              args: [-re, -f, lavfi, -i, "testsrc2=size=320x240:rate=25", -c:v, libx264, -preset, ultrafast, -f, "null", "-"]
        """.formatted(group);
  }
}
