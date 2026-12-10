package com.metopsis.core.it;

import com.metopsis.core.testing.TestMedia;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.core.command.FFmpegCommand;
import com.metopsis.core.command.FilePaths;
import com.metopsis.core.command.Input;
import com.metopsis.core.command.Output;
import com.metopsis.core.command.StreamSpecifier;
import com.metopsis.core.execution.Execution;
import com.metopsis.core.execution.ExecutionOptions;
import com.metopsis.core.execution.ExecutionResult;
import com.metopsis.core.execution.FFmpegExecutionException;
import com.metopsis.core.execution.Progress;
import com.metopsis.core.filter.FilterChain;
import com.metopsis.core.filter.FilterGraph;
import com.metopsis.core.filter.Filters;
import com.metopsis.core.probe.ProbeResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class ExecutionIT {

  /** An input that never ends: cancellation and timeouts are the only way out. */
  private static FFmpegCommand endless(Path target) {
    return FFmpegCommand.create()
        .global(g -> g.withOverwrite(true))
        .input(Input.lavfi("testsrc2=size=640x360:rate=25").readAtNativeRate())
        .output(Output.to(target).videoCodec("libx264").option("-preset", "ultrafast").pixelFormat("yuv420p"));
  }

  @Test
  void transcodesWithProgressAndProducesAPlayableFile() throws Exception {
    Path target = TestMedia.workDir().resolve("transcoded-480p.mp4");
    List<Progress> reports = new CopyOnWriteArrayList<>();

    ExecutionResult result =
        TestMedia.ffmpeg()
            .run(
                FFmpegCommand.create()
                    .global(g -> g.withOverwrite(true))
                    .input(Input.of(TestMedia.sample()))
                    .output(
                        Output.to(target)
                            .map(StreamSpecifier.video(0).fromInput(0))
                            .map(StreamSpecifier.audio().fromInput(0).asOptional())
                            .videoFilter(FilterChain.of(Filters.scale("min(854,iw)", "-2")))
                            .videoCodec("libx264")
                            .option("-preset", "ultrafast")
                            .pixelFormat("yuv420p")
                            .audioCodec("copy")),
                ExecutionOptions.defaults().onProgress(reports::add));

    ExecutionResult.Succeeded ok = result.orThrow();
    assertFalse(reports.isEmpty());
    Progress last = ok.lastProgress().orElseThrow();
    assertTrue(last.finished());
    assertEquals(150, last.frame());
    assertEquals(100.0, last.percentOf(Duration.ofSeconds(6)).getAsDouble(), 1e-9);

    ProbeResult probe = TestMedia.ffprobe().probe(target);
    assertEquals(854, probe.primaryVideo().orElseThrow().width());
    assertEquals(480, probe.primaryVideo().orElseThrow().height());
    assertEquals(1, probe.audioStreams().size());
  }

  @Test
  void singlePassHlsLadderDecodesOnceAndWritesAllRenditions() throws Exception {
    Path out = Files.createDirectories(TestMedia.workDir().resolve("hls"));
    FilterGraph ladder =
        FilterGraph.of(
            FilterChain.from("0:v:0").then(Filters.split(2)).to("s0", "s1"),
            FilterChain.from("s0").then(Filters.scale(1280, 720)).to("v0"),
            FilterChain.from("s1").then(Filters.scale(640, 360)).to("v1"));

    TestMedia.ffmpeg()
        .run(
            FFmpegCommand.create()
                .global(g -> g.withOverwrite(true))
                .input(Input.of(TestMedia.sample()))
                .filterGraph(ladder)
                .output(
                    Output.to(out.resolve("v%v/index.m3u8"))
                        .mapLabel("v0")
                        .mapLabel("v1")
                        .map(StreamSpecifier.audio(0).fromInput(0))
                        .map(StreamSpecifier.audio(0).fromInput(0))
                        .videoCodec("libx264")
                        .option("-preset", "ultrafast")
                        .pixelFormat("yuv420p")
                        .bitrate(StreamSpecifier.video(0), "2500k")
                        .bitrate(StreamSpecifier.video(1), "800k")
                        // keyframes exactly on segment boundaries, whatever the frame rate
                        .option("-force_key_frames", "expr:gte(t,n_forced*2)")
                        .audioCodec("aac")
                        .audioBitrate("128k")
                        .format("hls")
                        .option("-hls_time", "2")
                        .option("-hls_playlist_type", "vod")
                        .option("-hls_segment_type", "fmp4")
                        .option("-hls_segment_filename", FilePaths.argument(out.resolve("v%v/seg_%05d.m4s")))
                        .option("-master_pl_name", "master.m3u8")
                        .option("-var_stream_map", "v:0,a:0 v:1,a:1")))
        .orThrow();

    String master = Files.readString(out.resolve("master.m3u8"));
    assertTrue(master.contains("RESOLUTION=1280x720"), master);
    assertTrue(master.contains("RESOLUTION=640x360"), master);
    assertTrue(Files.exists(out.resolve("v0/index.m3u8")));
    assertTrue(Files.exists(out.resolve("v1/index.m3u8")));
    assertTrue(Files.readString(out.resolve("v1/index.m3u8")).contains("#EXT-X-ENDLIST"));
  }

  @Test
  void cancelStopsGracefullySoTheOutputIsStillFinalized() throws Exception {
    Path target = TestMedia.workDir().resolve("cancelled.mp4");
    AtomicReference<Progress> seen = new AtomicReference<>();
    try (Execution execution =
        TestMedia.ffmpeg().start(endless(target), ExecutionOptions.defaults().onProgress(seen::set))) {
      waitUntil(() -> seen.get() != null && seen.get().frame() >= 25, Duration.ofSeconds(15));
      execution.cancel();
      ExecutionResult result = execution.onExit().get(30, TimeUnit.SECONDS);

      assertInstanceOf(ExecutionResult.Cancelled.class, result);
      assertFalse(execution.isAlive());
      assertTrue(result.elapsed().compareTo(Duration.ofSeconds(9)) < 0, "'q' should stop ffmpeg well within the grace period");
    }
    // 'q' lets the muxer write the moov atom: the partial file is a valid MP4.
    assertTrue(TestMedia.ffprobe().probe(target).primaryVideo().isPresent());
  }

  @Test
  void timeoutStopsTheProcessAndIsReportedAsSuch() throws Exception {
    ExecutionResult result =
        TestMedia.ffmpeg()
            .run(
                endless(TestMedia.workDir().resolve("timeout.mp4")),
                ExecutionOptions.defaults().withTimeout(Duration.ofSeconds(2)));
    ExecutionResult.TimedOut timedOut = assertInstanceOf(ExecutionResult.TimedOut.class, result);
    assertEquals(Duration.ofSeconds(2), timedOut.timeout());
    assertThrows(FFmpegExecutionException.class, result::orThrow);
  }

  @Test
  void failureCarriesExitCodeAndErrorLines() throws Exception {
    ExecutionResult result =
        TestMedia.ffmpeg()
            .run(
                FFmpegCommand.create()
                    .input(Input.of(TestMedia.workDir().resolve("missing.mkv")))
                    .output(Output.discard()));
    ExecutionResult.Failed failed = assertInstanceOf(ExecutionResult.Failed.class, result);
    assertTrue(failed.exitCode() != 0);
    assertTrue(failed.errorSummary().contains("No such file"), failed.errorSummary());
  }

  @Test
  void interruptingTheCallerKillsFfmpegInsteadOfLeakingIt() throws Exception {
    AtomicReference<Throwable> thrown = new AtomicReference<>();
    AtomicReference<Execution> started = new AtomicReference<>();
    Thread caller =
        Thread.ofVirtual()
            .start(
                () -> {
                  try (Execution execution =
                      TestMedia.ffmpeg().start(endless(TestMedia.workDir().resolve("interrupted.mp4")))) {
                    started.set(execution);
                    execution.await();
                  } catch (Throwable t) {
                    thrown.set(t);
                  }
                });
    waitUntil(() -> started.get() != null && started.get().lastProgress().isPresent(), Duration.ofSeconds(15));
    caller.interrupt();
    caller.join(Duration.ofSeconds(30));

    assertInstanceOf(InterruptedException.class, thrown.get());
    assertFalse(started.get().isAlive());
    assertInstanceOf(ExecutionResult.Cancelled.class, started.get().onExit().get(5, TimeUnit.SECONDS));
  }

  @Test
  void handWrittenArgumentsCannotHangOnTheOverwritePrompt() throws Exception {
    Path existing = Files.writeString(TestMedia.workDir().resolve("exists.mp4"), "not a video");
    ExecutionResult result =
        TestMedia.ffmpeg()
            .runArguments(
                List.of("-f", "lavfi", "-i", "testsrc2=duration=1", existing.toString()),
                ExecutionOptions.defaults().withTimeout(Duration.ofSeconds(20)));
    // -n was added: FFmpeg refuses instead of asking on stdin
    ExecutionResult.Failed failed = assertInstanceOf(ExecutionResult.Failed.class, result);
    assertTrue(failed.errorSummary().contains("already exists"), failed.errorSummary());
  }

  @Test
  void aThrowingListenerDoesNotStallFfmpeg() throws Exception {
    ExecutionResult result =
        TestMedia.ffmpeg()
            .run(
                FFmpegCommand.create()
                    .input(Input.of(TestMedia.sample()))
                    .output(Output.discard()),
                ExecutionOptions.defaults()
                    .withTimeout(Duration.ofSeconds(60))
                    .onProgress(
                        p -> {
                          throw new IllegalStateException("listener bug");
                        })
                    .onLog(
                        l -> {
                          throw new IllegalStateException("listener bug");
                        }));
    assertTrue(result.isSuccess(), result.toString());
  }

  private static void waitUntil(java.util.function.BooleanSupplier condition, Duration timeout)
      throws InterruptedException {
    long deadline = System.nanoTime() + timeout.toNanos();
    while (!condition.getAsBoolean()) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError("Condition not met within " + timeout);
      }
      Thread.sleep(50);
    }
  }
}
