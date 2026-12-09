package com.metopsis.engine.it;

import com.metopsis.core.testing.TestMedia;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.core.command.FFmpegCommand;
import com.metopsis.core.command.Input;
import com.metopsis.core.command.Output;
import com.metopsis.core.command.StreamSpecifier;
import com.metopsis.core.probe.ProbeResult;
import com.metopsis.engine.EngineConfig;
import com.metopsis.engine.Job;
import com.metopsis.engine.JobEngine;
import com.metopsis.engine.JobStatus;
import com.metopsis.engine.jobfile.JobFileCompiler;
import com.metopsis.engine.jobfile.JobFileException;
import com.metopsis.engine.jobfile.JobFileParser;
import com.metopsis.engine.jobfile.Problem;
import com.metopsis.engine.store.InMemoryJobStore;
import com.metopsis.engine.task.TaskRegistry;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** Single streams of a multi-track source written to files of their own, through a job file. */
class ExtractIT {

  /** 4 s: video, Italian AC-3, English AAC, Italian SubRip. */
  static Path multiTrackSource(Path dir) throws Exception {
    Path srt = dir.resolve("it.srt");
    Files.writeString(srt, "1\n00:00:00,500 --> 00:00:02,000\nCiao\n\n2\n00:00:02,500 --> 00:00:03,500\nArrivederci\n");
    Path source = dir.resolve("movie.mkv");
    TestMedia.ffmpeg()
        .run(
            FFmpegCommand.create()
                .global(g -> g.withOverwrite(true))
                .input(Input.lavfi("testsrc2=size=320x240:rate=25:duration=4"))
                .input(Input.lavfi("sine=frequency=440:sample_rate=48000:duration=4"))
                .input(Input.lavfi("sine=frequency=660:sample_rate=48000:duration=4"))
                .input(Input.of(srt))
                .output(
                    Output.to(source)
                        .map(StreamSpecifier.video(0).fromInput(0))
                        .map(StreamSpecifier.audio(0).fromInput(1))
                        .map(StreamSpecifier.audio(0).fromInput(2))
                        .map(StreamSpecifier.subtitle(0).fromInput(3))
                        .videoCodec("libx264")
                        .option("-preset", "ultrafast")
                        .codec(StreamSpecifier.audio(0), "ac3")
                        .codec(StreamSpecifier.audio(1), "aac")
                        .subtitleCodec("srt")
                        .option("-metadata:s:a:0", "language=ita")
                        .option("-metadata:s:a:1", "language=eng")
                        .option("-metadata:s:s:0", "language=ita")))
        .orThrow();
    return source;
  }

  private static List<String> codecs(Path file) throws InterruptedException {
    return TestMedia.ffprobe().probe(file).streams().stream().map(s -> s.header().codecName().orElseThrow()).toList();
  }

  @Test
  void extractsOneAudioOneSubtitleAndTheVideo() throws Exception {
    Path dir = Files.createDirectories(TestMedia.workDir().resolve("extract"));
    multiTrackSource(dir);
    String yaml =
        """
        apiVersion: metopsis/v1
        kind: JobBatch
        jobs:
          - id: dub
            task: { type: extract, input: movie.mkv, output: out/movie.it.ac3, stream: 1 }
          - id: english
            task: { type: extract, input: movie.mkv, output: out/movie.en.m4a, stream: 2, codec: aac, bitrate: 96 }
          - id: subs
            task: { type: extract, input: movie.mkv, output: out/movie.it.vtt, stream: 3 }
          - id: video
            task: { type: extract, input: movie.mkv, output: out/movie.mp4, stream: 0 }
          - id: subs-mks
            task: { type: extract, input: movie.mkv, output: out/movie.it.mks, stream: 3 }
          - id: subs-ass
            task: { type: extract, input: movie.mkv, output: out/movie.it.ass, stream: 3 }
          - id: dub-m4a
            task: { type: extract, input: movie.mkv, output: out/movie.it.m4a, stream: 1 }
          - id: english-copy
            task: { type: extract, input: movie.mkv, output: out/movie.en.copy.m4a, stream: 2 }
        """;
    JobFileCompiler.Compilation compilation =
        JobFileCompiler.using(TestMedia.ffprobe())
            .checking(TestMedia.binary().capabilities())
            .compile(JobFileParser.relativeTo(dir).parse(yaml, "extract.yaml"));
    assertEquals(
        List.of("extract"),
        compilation.graph().nodes().stream().map(n -> n.spec().labels().get(JobFileCompiler.TYPE_LABEL)).distinct().toList(),
        "the job file's type, which the payload (an FFmpeg task) does not say");
    EngineConfig config = EngineConfig.defaults().withPollInterval(Duration.ofMillis(100)).withShutdownGrace(Duration.ofSeconds(1));
    try (JobEngine engine = JobEngine.start(config, new InMemoryJobStore(), TaskRegistry.withBuiltIns(TestMedia.ffmpeg()))) {
      for (Job j : engine.submit(compilation.graph())) {
        Job done = engine.whenTerminal(j.id()).get(120, TimeUnit.SECONDS);
        assertEquals(JobStatus.SUCCEEDED, done.status(), done.spec().name() + ": " + done.error());
      }
    }

    Path out = dir.resolve("out");
    ProbeResult dub = TestMedia.ffprobe().probe(out.resolve("movie.it.ac3"));
    assertEquals(List.of("ac3"), dub.streams().stream().map(s -> s.header().codecName().orElseThrow()).toList(), "copied, nothing else");
    ProbeResult english = TestMedia.ffprobe().probe(out.resolve("movie.en.m4a"));
    assertEquals("aac", english.audioStreams().getFirst().header().codecName().orElseThrow());
    assertEquals("eng", english.audioStreams().getFirst().header().language().orElseThrow(), "the language tag is kept");
    assertEquals(1, english.streams().size());
    String vtt = Files.readString(out.resolve("movie.it.vtt"));
    assertTrue(vtt.startsWith("WEBVTT") && vtt.contains("Arrivederci"), vtt);
    ProbeResult video = TestMedia.ffprobe().probe(out.resolve("movie.mp4"));
    assertEquals(List.of("h264"), video.streams().stream().map(s -> s.header().codecName().orElseThrow()).toList());
    // every container rule of StreamExtraction that the Sources page offers, through FFmpeg itself
    assertEquals(List.of("subrip"), codecs(out.resolve("movie.it.mks")), ".mks needs -f matroska: FFmpeg cannot pick it");
    assertTrue(Files.readString(out.resolve("movie.it.ass")).contains("[Events]"), "SubRip converted to ASS");
    assertEquals(List.of("ac3"), codecs(out.resolve("movie.it.m4a")), "AC-3 copied into the ipod muxer of .m4a");
    assertEquals(List.of("aac"), codecs(out.resolve("movie.en.copy.m4a")));

    // refused when compiled, with the fix, before anything runs
    String wrong = yaml.replace("output: out/movie.it.ac3, stream: 1", "output: out/movie.it.dts, stream: 1");
    JobFileException e =
        assertThrows(
            JobFileException.class,
            () -> JobFileCompiler.using(TestMedia.ffprobe()).compile(JobFileParser.relativeTo(dir).parse(wrong, "extract.yaml")));
    assertEquals(
        List.of("jobs[dub].task: stream 1 (ac3 ita) cannot be copied into .dts; it fits .ac3, .m4a, .mov, .mp4, .mka, or set codec: aac to re-encode it"),
        e.problems().stream().map(Problem::toString).toList());
  }
}
