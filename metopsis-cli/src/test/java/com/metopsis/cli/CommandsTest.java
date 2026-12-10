package com.metopsis.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegBinary;
import com.metopsis.core.MetopsisException;
import com.metopsis.core.command.FFmpegCommand;
import com.metopsis.core.command.Input;
import com.metopsis.core.command.Output;
import com.metopsis.core.command.StreamSpecifier;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Drives the commands as picocli would after parsing (fields set, then call()), against a real
 * FFmpeg. Skipped when FFmpeg is not installed.
 */
class CommandsTest {

  private static Path dir;
  private static Path media;

  @BeforeAll
  static void createMedia() throws Exception {
    FFmpegBinary binary;
    try {
      binary = FFmpegBinary.locate();
    } catch (MetopsisException e) {
      assumeTrue(false, "FFmpeg not installed");
      return;
    }
    dir = Files.createTempDirectory("metopsis-cli-");
    media = dir.resolve("in").resolve("clip.mp4");
    Files.createDirectories(media.getParent());
    FFmpeg.of(binary)
        .run(FFmpegCommand.create()
            .global(g -> g.withOverwrite(true))
            .input(Input.lavfi("testsrc2=size=854x480:rate=25:duration=8"))
            .input(Input.lavfi("sine=frequency=440:sample_rate=48000:duration=8"))
            .output(Output.to(media)
                .map(StreamSpecifier.input(0)).map(StreamSpecifier.input(1))
                .videoCodec("libx264").option("-preset", "ultrafast").pixelFormat("yuv420p")
                .audioCodec("aac").option("-metadata:s:a:0", "language=ita")))
        .orThrow();
  }

  private static final String BATCH =
      """
      apiVersion: metopsis/v1
      kind: JobBatch
      group: clip
      vars:
        in: in
        out: out
      defaults:
        retry: { attempts: 2, backoff: 1s }
      jobs:
        - id: clip
          task:
            type: hls
            input: ${in}/clip.mp4
            output: ${out}/clip
            hardware: { type: cpu, speed: fast }
            strategy: per-rendition
            segmentDuration: 2s
        - id: thumbs
          dependsOn: [clip]
          task: { type: thumbnails, input: "${in}/clip.mp4", output: "${out}/thumbs", every: 2s, width: 160 }
      """;

  record Captured(int exit, String out, String err) {}

  private static Captured run(RunCommand command) throws Exception {
    return run(command, StandardCharsets.UTF_8);
  }

  /** Runs with stdout/stderr encoded in {@code charset}, as a console with that code page would. */
  private static Captured run(RunCommand command, Charset charset) throws Exception {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ByteArrayOutputStream err = new ByteArrayOutputStream();
    command.out = new PrintStream(out, true, charset);
    command.err = new PrintStream(err, true, charset);
    int exit = command.call();
    return new Captured(exit, out.toString(charset), err.toString(charset));
  }

  private static RunCommand runCommand(Path file) {
    RunCommand c = new RunCommand();
    c.file = file;
    c.plain = true;
    return c;
  }

  @Test
  void dryRunPrintsThePlanWithoutRunningAnything() throws Exception {
    Path file = Files.writeString(dir.resolve("dry.yaml"), BATCH);
    RunCommand c = runCommand(file);
    c.dryRun = true;
    Captured r = run(c);
    assertEquals(ExitCodes.OK, r.exit(), r.err());
    assertTrue(r.out().contains("480p"), r.out());
    assertTrue(r.out().contains("clip/master  [default]  after"), r.out());
    assertTrue(r.out().contains("thumbs  [default]  after clip/master"), r.out());
    assertTrue(Files.notExists(dir.resolve("out")));
  }

  @Test
  void legacyCodePageConsolesGetAsciiSymbols() throws Exception {
    Path file = Files.writeString(dir.resolve("ascii.yaml"), BATCH);
    RunCommand c = runCommand(file);
    c.dryRun = true;
    Captured r = run(c, Charset.forName("windows-1252"));
    assertEquals(ExitCodes.OK, r.exit(), r.err());
    assertTrue(r.out().contains("clip.mp4 -> "), r.out());
    assertTrue(!r.out().contains("?"), r.out());
  }

  @Test
  void runsABatchEndToEnd() throws Exception {
    Path file = Files.writeString(dir.resolve("batch.yaml"), BATCH);
    Captured r = run(runCommand(file));
    assertEquals(ExitCodes.OK, r.exit(), r.out() + r.err());
    assertTrue(r.err().contains("pool 'cpu' is not configured") || r.out().contains("✓ clip/video-480p"), r.err());
    assertTrue(r.out().contains("✓ thumbs"), r.out());
    assertTrue(r.out().contains("succeeded"), r.out());
    assertTrue(Files.readString(dir.resolve("out/clip/master.m3u8")).contains("RESOLUTION=854x480"));
    try (var thumbs = Files.list(dir.resolve("out/thumbs"))) {
      assertTrue(thumbs.count() >= 4, "one thumbnail every 2 s of 8 s");
    }
  }

  @Test
  void aFailingJobFailsTheRunAndSkipsItsDependents() throws Exception {
    Path file = Files.writeString(dir.resolve("failing.yaml"),
        """
        apiVersion: metopsis/v1
        kind: JobBatch
        jobs:
          - id: broken
            task: { type: ffmpeg, args: [-i, does-not-exist.mkv, -f, "null", "-"] }
          - id: after
            dependsOn: [broken]
            task: { type: ffmpeg, args: [-f, lavfi, -i, "testsrc2=duration=1", -f, "null", "-"] }
        """);
    Captured r = run(runCommand(file));
    assertEquals(ExitCodes.JOBS_FAILED, r.exit(), r.out());
    assertTrue(r.out().contains("✗ broken"), r.out());
    assertTrue(r.out().contains("No such file"), r.out());
    assertTrue(r.out().contains("– after  skipped: dependency 'broken' failed"), r.out());
  }

  @Test
  void invalidFilesExitWith2AndListProblems() throws Exception {
    Path file = Files.writeString(dir.resolve("invalid.yaml"),
        """
        apiVersion: metopsis/v1
        kind: JobBatch
        jobs:
          - id: x
            task: { type: hls, input: missing.mkv, output: out, codec: h266 }
        """);
    ValidateCommand v = new ValidateCommand();
    v.file = file;
    ByteArrayOutputStream err = new ByteArrayOutputStream();
    v.err = new PrintStream(err, true, StandardCharsets.UTF_8);
    assertEquals(ExitCodes.INVALID, (int) v.call());
    String text = err.toString(StandardCharsets.UTF_8);
    assertTrue(text.contains("jobs[0].task.codec: unknown value 'h266'"), text);

    Path missingInput = Files.writeString(dir.resolve("missing-input.yaml"),
        BATCH.replace("${in}/clip.mp4\n", "${in}/nope.mp4\n"));
    ValidateCommand v2 = new ValidateCommand();
    v2.file = missingInput;
    ByteArrayOutputStream err2 = new ByteArrayOutputStream();
    v2.err = new PrintStream(err2, true, StandardCharsets.UTF_8);
    assertEquals(ExitCodes.INVALID, (int) v2.call());
    assertTrue(err2.toString(StandardCharsets.UTF_8).contains("jobs[clip].task.input: input"), err2.toString(StandardCharsets.UTF_8));

    v.variables = Map.of();
    v.file = dir.resolve("no-such.yaml");
    assertEquals(ExitCodes.INVALID, (int) v.call());
  }

  @Test
  void encryptionNeedsAKeyStore() throws Exception {
    Path file = Files.writeString(dir.resolve("encrypted.yaml"),
        """
        apiVersion: metopsis/v1
        kind: JobBatch
        jobs:
          - id: clip
            task: { type: hls, input: in/clip.mp4, output: out/encrypted, ladder: [360p], encryption: aes-128 }
        """);
    ValidateCommand without = new ValidateCommand();
    without.file = file;
    ByteArrayOutputStream err = new ByteArrayOutputStream();
    without.err = new PrintStream(err, true, StandardCharsets.UTF_8);
    assertEquals(ExitCodes.INVALID, (int) without.call());
    assertTrue(err.toString(StandardCharsets.UTF_8).contains("jobs[clip].task.encryption: needs a key store"), err.toString(StandardCharsets.UTF_8));

    ValidateCommand with = new ValidateCommand();
    with.file = file;
    with.keyStore = dir.resolve("keys");
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    with.out = new PrintStream(out, true, StandardCharsets.UTF_8);
    with.err = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
    assertEquals(ExitCodes.OK, (int) with.call());
    String text = out.toString(StandardCharsets.UTF_8);
    assertTrue(text.contains("key") && text.contains("encrypt"), text);
  }

  @Test
  void probePrintsStreams() throws Exception {
    ProbeCommand p = new ProbeCommand();
    p.input = media.toString();
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    p.out = new PrintStream(out, true, StandardCharsets.UTF_8);
    assertEquals(ExitCodes.OK, (int) p.call());
    String text = out.toString(StandardCharsets.UTF_8);
    assertTrue(text.contains("video     h264       854x480 yuv420p 25.000 fps"), text);
    assertTrue(text.contains("audio     aac        48000 Hz 1 ch [ita] default"), text);
  }
}
