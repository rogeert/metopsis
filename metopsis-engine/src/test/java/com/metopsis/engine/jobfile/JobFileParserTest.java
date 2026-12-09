package com.metopsis.engine.jobfile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.engine.RetryPolicy;
import com.metopsis.engine.jobfile.JobFile.TaskDefinition;
import com.metopsis.engine.jobfile.internal.Durations;
import com.metopsis.core.media.EncoderSpeed;
import com.metopsis.core.media.VideoCodec;
import com.metopsis.core.media.hardware.Nvenc;
import com.metopsis.core.media.packaging.HlsContent;
import com.metopsis.core.media.packaging.PackagingStrategy;
import com.metopsis.core.media.packaging.TrackOptions;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class JobFileParserTest {

  private static final Path BASE = Path.of("/batches");

  private static JobFileParser parser() {
    return JobFileParser.relativeTo(BASE).withEnvironment(Map.of("MEDIA", "/srv/media")::get);
  }

  private static final String FULL =
      """
      apiVersion: metopsis/v1
      kind: JobBatch
      group: movie-4335
      vars:
        in: ${env:MEDIA}/in
        out: out
      defaults:
        priority: 60
        retry: { attempts: 3, backoff: 10s, maxBackoff: 2m }
        labels: { owner: rogeert }
      jobs:
        - id: movie
          name: The Movie
          pool: nvenc
          timeout: 2h
          task:
            type: hls
            input: ${in}/movie.mkv
            output: ${out}/movie
            ladder: [1080p, 720p, { name: tiny, width: 426, height: 240, bitrate: 300 }]
            codec: hevc
            hardware: { type: nvenc, device: 1, speed: quality }
            strategy: per-rendition
            segmentDuration: 4s
            audio: { languages: [ita, eng], bitrate: 160 }
            subtitles: no-such-thing-is-a-string-not-false
        - id: thumbs
          dependsOn: [movie]
          retry: 1
          task: { type: thumbnails, input: "${in}/movie.mkv", output: "${out}/thumbs", every: 30s, width: 480 }
        - id: raw
          task:
            type: ffmpeg
            args: [-i, "${in}/x.mov", -c, copy, "${out}/x.mp4"]
            mediaDuration: 90
      """;

  @Test
  void parsesAFullFile() {
    JobFileException e = assertThrows(JobFileException.class, () -> parser().parse(FULL, "batch.yaml"));
    // YAML 1.2 core schema: the value is a string, so the boolean field rejects it with a path
    assertEquals(List.of(new Problem("jobs[0].task.subtitles", "expected true or false, found 'no-such-thing-is-a-string-not-false'")), e.problems());

    JobFile file = parser().parse(FULL.replace("no-such-thing-is-a-string-not-false", "false"), "batch.yaml");
    assertEquals(Optional.of("movie-4335"), file.group());
    assertEquals(3, file.jobs().size());

    JobFile.JobDefinition movie = file.jobs().getFirst();
    assertEquals("The Movie", movie.name());
    assertEquals(60, movie.priority());
    assertEquals(Optional.of("nvenc"), movie.pool());
    assertEquals(Optional.of(Duration.ofHours(2)), movie.timeout());
    assertEquals(new RetryPolicy(3, Duration.ofSeconds(10), 2.0, Duration.ofMinutes(2)), movie.retry());
    assertEquals(Map.of("owner", "rogeert"), movie.labels());

    TaskDefinition.Hls hls = assertInstanceOf(TaskDefinition.Hls.class, movie.task());
    // Absolute on the running OS: "/srv/..." is drive-relative on Windows and resolves to "C:\srv\...".
    assertEquals(Path.of("/srv/media/in/movie.mkv").toAbsolutePath(), hls.input());
    assertEquals(BASE.toAbsolutePath().resolve("out/movie"), hls.output()); // relative to the file
    assertEquals(List.of("1080p", "720p", "tiny"), hls.ladder().rungs().stream().map(r -> r.name()).toList());
    assertEquals(VideoCodec.HEVC, hls.codec());
    assertEquals(new Nvenc(1, EncoderSpeed.QUALITY, true), hls.hardware());
    assertEquals(PackagingStrategy.PER_RENDITION, hls.strategy());
    assertEquals(Duration.ofSeconds(4), hls.segmentDuration());
    assertEquals(Set.of("ita", "eng"), hls.audio().languages());
    assertEquals(160, hls.audio().bitrateKbps());

    JobFile.JobDefinition thumbs = file.jobs().get(1);
    assertEquals(List.of("movie"), thumbs.dependsOn());
    assertEquals(1, thumbs.retry().maxAttempts());
    TaskDefinition.Thumbnails t = assertInstanceOf(TaskDefinition.Thumbnails.class, thumbs.task());
    assertEquals(Duration.ofSeconds(30), t.every());
    assertEquals(480, t.width());

    TaskDefinition.Ffmpeg raw = assertInstanceOf(TaskDefinition.Ffmpeg.class, file.jobs().get(2).task());
    assertEquals(List.of("-i", "/srv/media/in/x.mov", "-c", "copy", "out/x.mp4"), raw.arguments());
    assertEquals(Optional.of(Duration.ofSeconds(90)), raw.mediaDuration());
    assertEquals(BASE.toAbsolutePath(), raw.workingDirectory()); // "out/x.mp4" in args is relative to the file
  }

  @Test
  void reportsEveryProblemWithItsPathAndAHint() {
    String yaml =
        """
        apiVersion: metopsis/v2
        kind: JobBatch
        jobs:
          - id: a
            prority: 5
            task: { type: hls, input: in.mkv, codec: vp9, hardware: gpu }
          - id: a
            dependsOn: [b, aa]
            task: { type: transcode }
          - id: c
            dependsOn: [c]
            task: { type: ffmpeg, args: [ffmpeg, -i, x] }
        """;
    JobFileException e = assertThrows(JobFileException.class, () -> parser().parse(yaml, "bad.yaml"));
    List<String> messages = e.problems().stream().map(Problem::toString).toList();
    assertTrue(messages.contains("apiVersion: unsupported 'metopsis/v2'; expected metopsis/v1"), messages.toString());
    assertTrue(messages.contains("jobs[0].prority: unknown key; did you mean 'priority'?"), messages.toString());
    assertTrue(messages.contains("jobs[0].task.output: is required"), messages.toString());
    assertTrue(messages.stream().anyMatch(m -> m.startsWith("jobs[0].task.codec: unknown value 'vp9'")), messages.toString());
    assertTrue(messages.stream().anyMatch(m -> m.startsWith("jobs[0].task.hardware.type: unknown hardware 'gpu'")), messages.toString());
    assertTrue(messages.contains("jobs[1].id: duplicate id 'a'"), messages.toString());
    assertTrue(messages.stream().anyMatch(m -> m.startsWith("jobs[1].task.type: unknown task type 'transcode'")), messages.toString());
    assertTrue(messages.contains("jobs[c].dependsOn: a job cannot depend on itself"), messages.toString());
    assertTrue(messages.contains("jobs[2].task.args[0]: leave out the ffmpeg executable; it is located by Metopsis"), messages.toString());
  }

  @Test
  void undefinedVariablesAreReportedAndOverridesWin() {
    String yaml =
        """
        apiVersion: metopsis/v1
        kind: JobBatch
        vars: { name: movie }
        jobs:
          - id: x
            task: { type: ffmpeg, args: ["${name}", "${missing}", "$${literal}"] }
        """;
    JobFileException e = assertThrows(JobFileException.class, () -> parser().parse(yaml, "v.yaml"));
    assertTrue(e.getMessage().contains("variable 'missing' is not defined; define it under vars: or pass --set missing=..."), e.getMessage());

    JobFile file = parser().withVariable("missing", "found").withVariable("name", "override").parse(yaml, "v.yaml");
    assertEquals(List.of("override", "found", "${literal}"),
        ((TaskDefinition.Ffmpeg) file.jobs().getFirst().task()).arguments());
  }

  @Test
  void unquotedVariablesInFlowStyleGetAHint() {
    String yaml = "apiVersion: metopsis/v1\nkind: JobBatch\njobs:\n  - { id: x, task: { type: ffmpeg, args: [${a}] } }\n";
    JobFileException e = assertThrows(JobFileException.class, () -> parser().parse(yaml, "flow.yaml"));
    assertTrue(e.getMessage().contains("quote values that contain ${...}"), e.getMessage());
  }

  @Test
  void yamlSyntaxErrorsAreReported() {
    JobFileException e = assertThrows(JobFileException.class, () -> parser().parse("jobs: [a, b\n", "broken.yaml"));
    assertTrue(e.getMessage().startsWith("invalid YAML:"), e.getMessage());
    assertThrows(JobFileException.class, () -> parser().parse("a: 1\na: 2\n", "dup.yaml"));
  }

  @Test
  void parsesDurations() {
    assertEquals(Optional.of(Duration.ofMillis(500)), Durations.parse("500ms"));
    assertEquals(Optional.of(Duration.ofMillis(1500)), Durations.parse("1.5s"));
    assertEquals(Optional.of(Duration.ofMinutes(90)), Durations.parse("1h30m"));
    assertEquals(Optional.of(Duration.ofDays(1)), Durations.parse("1d"));
    assertEquals(Optional.of(Duration.ofSeconds(6)), Durations.parse("PT6S"));
    assertEquals(Optional.of(Duration.ofSeconds(6)), Durations.parse(6));
    assertEquals(Optional.of(Duration.ofMillis(2500)), Durations.parse(2.5));
    assertEquals(Optional.empty(), Durations.parse("6 seconds"));
    assertEquals(Optional.empty(), Durations.parse("10m5"));
  }

  private static final String TRACKS =
      """
      apiVersion: metopsis/v1
      kind: JobBatch
      jobs:
        - id: radio
          task: { type: hls, input: show.flac, output: out/show, video: false, subtitles: false }
        - id: dub
          dependsOn: [radio]
          task:
            type: hls-audio
            input: show.ita.ac3
            output: out/show
            track: 1
            language: ITA
            name: it-dub
            title: Italiano (doppiaggio)
            default: true
            bitrate: 96
        - id: subs
          dependsOn: dub
          task: { type: hls-subtitles, input: show.ita.srt, output: out/show, language: it, forced: true }
      """;

  @Test
  void parsesAudioOnlyPackagesAndTracksAddedToAPackage() {
    JobFile file = parser().parse(TRACKS, "tracks.yaml");

    TaskDefinition.Hls radio = assertInstanceOf(TaskDefinition.Hls.class, file.jobs().getFirst().task());
    assertEquals(Set.of(HlsContent.AUDIO), radio.contents());

    TaskDefinition.HlsTracks dub = assertInstanceOf(TaskDefinition.HlsTracks.class, file.jobs().get(1).task());
    assertEquals("hls-audio", dub.type());
    assertEquals(BASE.toAbsolutePath().resolve("out/show"), dub.output());
    assertEquals(
        TrackOptions.defaults().withTrack(1).withLanguage("ita").withName("it-dub").withTitle("Italiano (doppiaggio)").withDefault(true),
        dub.tracks());
    assertEquals(96, dub.audio().bitrateKbps());

    TaskDefinition.HlsTracks subs = assertInstanceOf(TaskDefinition.HlsTracks.class, file.jobs().get(2).task());
    assertEquals(HlsContent.SUBTITLES, subs.content());
    assertTrue(subs.tracks().forced());
    assertEquals(List.of("dub"), file.jobs().get(2).dependsOn());
  }

  @Test
  void addedTrackProblemsHaveTheirPaths() {
    String yaml =
        """
        apiVersion: metopsis/v1
        kind: JobBatch
        jobs:
          - id: a
            task: { type: hls, input: x.mkv, output: out, video: false, audio: false }
          - id: b
            task: { type: hls-subtitles, input: x.srt, output: out, bitrate: 96, language: italian, name: "it/x", track: 1, languages: [ita] }
          - id: c
            task: { type: hls, input: x.mkv, output: out, video: false, ladder: uhd }
        """;
    JobFileException e = assertThrows(JobFileException.class, () -> parser().parse(yaml, "bad.yaml"));
    List<String> messages = e.problems().stream().map(Problem::toString).toList();
    assertTrue(messages.contains(
        "jobs[0].task.video: a package needs video or audio; to add subtitles to an existing package, use type: hls-subtitles"), messages.toString());
    assertTrue(messages.stream().anyMatch(m -> m.startsWith("jobs[1].task.bitrate: unknown key")), messages.toString());
    assertTrue(messages.contains("jobs[1].task.language: an ISO 639 code: ita, it, eng, ..."), messages.toString());
    assertTrue(messages.contains("jobs[1].task.name: a folder name: letters, digits, - and _ only"), messages.toString());
    assertTrue(messages.contains(
        "jobs[1].task.languages: choose tracks by position (track) or by language (languages), not both"), messages.toString());
    assertTrue(messages.contains("jobs[2].task.ladder: has no effect with video: false"), messages.toString());
  }

  @Test
  void parsesScheduledStartsAndJobsOfOtherBatchesToWaitFor() {
    String yaml =
        """
        apiVersion: metopsis/v1
        kind: JobBatch
        defaults:
          startAt: 2026-12-08T02:00:00+01:00
          after:
            - { group: movie-4335, job: package }
        jobs:
          - id: thumbs
            task: { type: thumbnails, input: a.mkv, output: t }
          - id: more
            dependsOn: [thumbs]
            startAt: 2026-12-08T03:30
            after: [0b7e6c0e-6d8a-4c1e-9a31-2f5d0c1e9b11]
            task: { type: thumbnails, input: a.mkv, output: u }
        """;
    JobFile file = parser().parse(yaml, "night.yaml");
    JobFile.JobDefinition thumbs = file.jobs().get(0);
    JobFile.JobDefinition more = file.jobs().get(1);
    assertEquals(Optional.of(java.time.Instant.parse("2026-12-08T01:00:00Z")), thumbs.startAt(), "the batch's start");
    assertEquals(List.of(new JobFile.After.ByKey("movie-4335", "package")), thumbs.after(), "the batch's after, on a job waiting for nothing in the file");
    assertEquals(
        Optional.of(java.time.LocalDateTime.parse("2026-12-08T03:30").atZone(java.time.ZoneId.systemDefault()).toInstant()),
        more.startAt(),
        "without an offset: the server's time zone");
    assertEquals(List.of(new JobFile.After.ById("0b7e6c0e-6d8a-4c1e-9a31-2f5d0c1e9b11")), more.after(), "it waits for thumbs, which waits for the batch");

    String bad =
        """
        apiVersion: metopsis/v1
        kind: JobBatch
        jobs:
          - id: a
            startAt: tomorrow
            after: [{ group: x }, 3]
            task: { type: thumbnails, input: a.mkv, output: t }
        """;
    List<String> messages = assertThrows(JobFileException.class, () -> parser().parse(bad, "bad.yaml")).problems().stream().map(Problem::toString).toList();
    assertTrue(messages.contains("jobs[0].startAt: expected a date and time such as 2026-12-08T02:00 or 2026-12-08T02:00:00+01:00, found 'tomorrow'"), messages.toString());
    assertTrue(messages.contains("jobs[0].after[0].job: is required"), messages.toString());
    assertTrue(messages.contains("jobs[0].after[1]: expected { group: <batch>, job: <id in its file> } or a job id"), messages.toString());
  }

  @Test
  void parsesThePickedTracksOfAPackage() {
    String yaml =
        """
        apiVersion: metopsis/v1
        kind: JobBatch
        jobs:
          - id: movie
            task: { type: hls, input: movie.mkv, output: out, video: { track: 1 }, audio: { tracks: [3, 1], bitrate: 160 }, subtitles: { tracks: [2] } }
        """;
    TaskDefinition.Hls hls = assertInstanceOf(TaskDefinition.Hls.class, parser().parse(yaml, "picks.yaml").jobs().getFirst().task());
    assertEquals(
        com.metopsis.core.media.packaging.TrackPicks.none().withVideo(1).withAudio(List.of(3, 1)).withSubtitles(List.of(2)), hls.picks());
    assertEquals(Set.of(HlsContent.VIDEO, HlsContent.AUDIO, HlsContent.SUBTITLES), hls.contents());
    assertEquals(160, hls.audio().bitrateKbps());

    String bad =
        """
        apiVersion: metopsis/v1
        kind: JobBatch
        jobs:
          - id: movie
            task: { type: hls, input: movie.mkv, output: out, video: { }, audio: { tracks: [1, 1, 0, x], languages: [ita] }, subtitles: { tracks: [] } }
        """;
    List<String> messages = assertThrows(JobFileException.class, () -> parser().parse(bad, "bad.yaml")).problems().stream().map(Problem::toString).toList();
    assertTrue(messages.contains("jobs[0].task.video.track: is required: the video track to package (1 is the first)"), messages.toString());
    assertTrue(messages.contains("jobs[0].task.audio.tracks[1]: track 1 is listed twice"), messages.toString());
    assertTrue(messages.contains("jobs[0].task.audio.tracks[2]: track numbers start at 1, found 0"), messages.toString());
    assertTrue(messages.contains("jobs[0].task.audio.tracks[3]: expected a track number (1 is the first), found 'x'"), messages.toString());
    assertTrue(messages.contains("jobs[0].task.audio.tracks: choose audio by track or by language, not both"), messages.toString());
    assertTrue(messages.contains("jobs[0].task.subtitles.tracks: is required: the subtitle tracks to package (1 is the first), or subtitles: false"), messages.toString());
  }

  @Test
  void parsesExtractTasksAndTheirProblems() {
    String yaml =
        """
        apiVersion: metopsis/v1
        kind: JobBatch
        jobs:
          - id: dub
            task: { type: extract, input: movie.mkv, output: out/movie.it.mka, stream: 2 }
          - id: aac
            task: { type: extract, input: movie.mkv, output: out/movie.en.m4a, stream: 3, codec: aac, bitrate: 160 }
        """;
    JobFile file = parser().parse(yaml, "extract.yaml");
    TaskDefinition.Extract dub = assertInstanceOf(TaskDefinition.Extract.class, file.jobs().getFirst().task());
    assertEquals(BASE.toAbsolutePath().resolve("out/movie.it.mka"), dub.output());
    assertEquals(2, dub.stream());
    assertEquals(com.metopsis.core.media.extract.StreamExtraction.Codec.COPY, dub.codec());
    assertEquals(java.util.OptionalInt.empty(), dub.bitrateKbps());
    TaskDefinition.Extract aac = assertInstanceOf(TaskDefinition.Extract.class, file.jobs().get(1).task());
    assertEquals(java.util.OptionalInt.of(160), aac.bitrateKbps());

    String bad =
        """
        apiVersion: metopsis/v1
        kind: JobBatch
        jobs:
          - id: a
            task: { type: extract, input: movie.mkv, output: x.mka, bitrate: 96, codec: flac, title: x }
          - id: b
            task: { type: extract, input: movie.mkv, output: x.mka, stream: -1 }
        """;
    List<String> messages = assertThrows(JobFileException.class, () -> parser().parse(bad, "bad.yaml")).problems().stream().map(Problem::toString).toList();
    assertTrue(messages.contains("jobs[0].task.stream: is required: the stream's index, as metopsis probe lists it"), messages.toString());
    assertTrue(messages.stream().anyMatch(m -> m.startsWith("jobs[0].task.codec: ")), messages.toString());
    assertTrue(messages.stream().anyMatch(m -> m.startsWith("jobs[0].task.title: unknown key")), messages.toString());
    assertTrue(messages.contains("jobs[1].task.stream: must be between 0 and 9999, found -1"), messages.toString());
  }

  @Test
  void theExamplesParse() throws IOException {
    // the examples are documentation: they must stay valid as the format changes
    Path examples = Path.of("..", "examples", "jobs");
    List<Path> files;
    try (var listing = Files.list(examples)) {
      files = listing.filter(f -> f.toString().endsWith(".yaml")).sorted().toList();
    }
    assertTrue(files.size() >= 2, files.toString());
    // movie.yaml reads ${env:HOME}
    JobFileParser parser = JobFileParser.relativeTo(BASE).withEnvironment(Map.of("HOME", "/home/me")::get);
    for (Path file : files) {
      JobFile parsed = parser.parse(Files.readString(file), file.getFileName().toString());
      assertTrue(!parsed.jobs().isEmpty(), file.toString());
    }
    JobFile tracks = parser.parse(Files.readString(examples.resolve("add-tracks.yaml")), "add-tracks.yaml");
    assertEquals(List.of("hls-audio", "hls-subtitles", "hls"), tracks.jobs().stream().map(j -> j.task().type()).toList());
  }
}
