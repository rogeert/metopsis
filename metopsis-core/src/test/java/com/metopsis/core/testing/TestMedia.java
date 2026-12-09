package com.metopsis.core.testing;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegBinary;
import com.metopsis.core.FFprobe;
import com.metopsis.core.MetopsisException;
import com.metopsis.core.command.FFmpegCommand;
import com.metopsis.core.command.Input;
import com.metopsis.core.command.Output;
import com.metopsis.core.command.StreamSpecifier;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Shared FFmpeg installation and generated test media for all integration tests. */
public final class TestMedia {

  private static FFmpegBinary binary;
  private static Path workDir;
  private static Path sample;

  private TestMedia() {}

  public static synchronized FFmpegBinary binary() {
    if (binary == null) {
      try {
        binary = FFmpegBinary.locate();
      } catch (MetopsisException e) {
        assumeTrue(false, "FFmpeg not installed: " + e.getMessage());
      }
    }
    return binary;
  }

  public static FFmpeg ffmpeg() {
    return FFmpeg.of(binary());
  }

  public static FFprobe ffprobe() {
    return FFprobe.of(binary());
  }

  public static synchronized Path workDir() throws IOException {
    if (workDir == null) {
      workDir = Files.createTempDirectory("metopsis-it-");
    }
    return workDir;
  }

  /** 6 s of 1280x720@25 H.264 + stereo AAC (Italian), generated once per JVM. */
  public static synchronized Path sample() throws IOException, InterruptedException {
    if (sample == null) {
      Path target = workDir().resolve("sample.mp4");
      ffmpeg()
          .run(
              FFmpegCommand.create()
                  .global(g -> g.withOverwrite(true))
                  .input(Input.lavfi("testsrc2=size=1280x720:rate=25:duration=6"))
                  .input(Input.lavfi("sine=frequency=440:sample_rate=48000:duration=6"))
                  .output(
                      Output.to(target)
                          .map(StreamSpecifier.video(0).fromInput(0))
                          .map(StreamSpecifier.audio(0).fromInput(1))
                          .videoCodec("libx264")
                          .option("-preset", "ultrafast")
                          .pixelFormat("yuv420p")
                          .audioCodec("aac")
                          .audioChannels(2)
                          .option("-metadata:s:a:0", "language=ita")))
          .orThrow();
      sample = target;
    }
    return sample;
  }
}
