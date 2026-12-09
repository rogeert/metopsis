package com.metopsis.engine.it;

import com.metopsis.core.testing.TestMedia;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.core.command.FFmpegCommand;
import com.metopsis.core.command.Input;
import com.metopsis.core.command.Output;
import com.metopsis.core.probe.ProbeResult;
import com.metopsis.core.hls.MasterPlaylist;
import com.metopsis.core.hls.PlaylistParser;
import com.metopsis.core.hls.Rendition;
import com.metopsis.engine.Job;
import com.metopsis.engine.JobEngine;
import com.metopsis.engine.JobStatus;
import com.metopsis.engine.jobfile.JobFile;
import com.metopsis.engine.jobfile.JobFileCompiler;
import com.metopsis.engine.jobfile.JobFileException;
import com.metopsis.engine.jobfile.JobFileParser;
import com.metopsis.engine.jobfile.Problem;
import com.metopsis.engine.task.TaskRegistry;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** Audio-only packages, and a dub and a subtitle file added to a package, through job files. */
class TrackJobsIT {

  private static JobEngine engine() {
    return JobEngine.builder()
        .tasks(TaskRegistry.withBuiltIns(TestMedia.ffmpeg()))
        .pool("default", 4)
        .pool("cpu", 2)
        .shutdownGrace(Duration.ofSeconds(1))
        .build();
  }

  /** Compiles a job file in {@code dir} and runs it to the end; every job must succeed. */
  private static void run(Path dir, String yaml) throws Exception {
    JobFile file = JobFileParser.relativeTo(dir).parse(yaml, "tracks.yaml");
    JobFileCompiler.Compilation compilation =
        JobFileCompiler.using(TestMedia.ffprobe())
            .checking(TestMedia.binary().capabilities())
            .keyStore(dir.resolve("keys"))
            .compile(file);
    try (JobEngine engine = engine()) {
      List<Job> done = new ArrayList<>();
      for (Job j : engine.submit(compilation.graph())) {
        done.add(engine.whenDone(j.id()).get(120, TimeUnit.SECONDS));
      }
      done.forEach(j -> assertEquals(JobStatus.SUCCEEDED, j.status(), j.spec().name() + ": " + j.error()));
    }
  }

  @Test
  void aDubAddedToAnEncryptedPackageIsEncryptedWithTheSameKey() throws Exception {
    Path dir = Files.createDirectories(TestMedia.workDir().resolve("tracks-encrypted"));
    TestMedia.ffmpeg()
        .run(
            FFmpegCommand.create()
                .global(g -> g.withOverwrite(true))
                .input(Input.lavfi("sine=frequency=330:sample_rate=48000:duration=6"))
                .output(Output.to(dir.resolve("dub.ac3")).audioCodec("ac3").audioChannels(2)))
        .orThrow();
    Files.copy(TestMedia.sample(), dir.resolve("movie.mp4"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    run(
        dir,
        """
        apiVersion: metopsis/v1
        kind: JobBatch
        jobs:
          - id: movie
            task: { type: hls, input: movie.mp4, output: out, ladder: [360p], hardware: { type: cpu, speed: fast }, segmentDuration: 2s, encryption: aes-128 }
          - id: dub
            dependsOn: [movie]
            task: { type: hls-audio, input: dub.ac3, output: out, language: fra, segmentDuration: 2s }
        """);

    Path out = dir.resolve("out");
    MasterPlaylist master = PlaylistParser.parseMaster(Files.readString(out.resolve("master.m3u8")));
    String keyUri = master.sessionKeys().getFirst().uri();
    assertTrue(master.renditions().stream().anyMatch(r -> r.uri().equals("audio/fr/playlist.m3u8")), master.toString());
    Path key = dir.resolve("keys").resolve(keyUri.substring("metopsis-key:".length()) + ".key");
    assertEquals(16, Files.size(key));
    for (String rendition : List.of("video/360p", "audio/fr")) {
      Path folder = out.resolve(rendition);
      assertFalse(Files.exists(folder.resolve(".clear")), rendition);
      String playlist = Files.readString(folder.resolve("playlist.m3u8"));
      assertTrue(playlist.contains("#EXT-X-KEY:METHOD=AES-128,URI=\"" + keyUri + "\""), rendition + ": " + playlist);
      // decodable with the package's key, given to FFmpeg as a local file
      Files.copy(key, folder.resolve("local.key"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
      Files.writeString(folder.resolve("local.m3u8"), playlist.replace(keyUri, "local.key"));
      TestMedia.ffmpeg()
          .run(
              FFmpegCommand.create()
                  .global(g -> g.withOverwrite(true))
                  .input(Input.of(folder.resolve("local.m3u8")).option("-allowed_extensions", "ALL"))
                  .output(Output.to(Path.of("-")).format("null")))
          .orThrow();
    }
  }

  @Test
  void aDubAndASubtitleFileAreAddedToAPackage() throws Exception {
    Path dir = Files.createDirectories(TestMedia.workDir().resolve("tracks-add"));
    Path dub = dir.resolve("dub.ac3");
    TestMedia.ffmpeg()
        .run(
            FFmpegCommand.create()
                .global(g -> g.withOverwrite(true))
                .input(Input.lavfi("sine=frequency=330:sample_rate=48000:duration=6"))
                .output(Output.to(dub).audioCodec("ac3").audioChannels(2)))
        .orThrow();
    Files.copy(TestMedia.sample(), dir.resolve("movie.mp4"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    Files.writeString(dir.resolve("movie.ita.srt"), "1\n00:00:01,000 --> 00:00:03,000\nCiao\n\n2\n00:00:04,000 --> 00:00:05,500\nCiao ciao\n");

    String batch =
        """
        apiVersion: metopsis/v1
        kind: JobBatch
        jobs:
          - id: movie
            task: { type: hls, input: movie.mp4, output: out, ladder: [360p], hardware: { type: cpu, speed: fast }, segmentDuration: 2s }
          - id: dub
            dependsOn: [movie]
            task: { type: hls-audio, input: dub.ac3, output: out, language: ita, title: Italiano (doppiaggio), default: true, segmentDuration: 2s }
          - id: subs
            dependsOn: [movie]
            task: { type: hls-subtitles, input: movie.ita.srt, output: out, language: ita }
        """;
    // the movie already has Italian audio: an Italian dub would overwrite it
    JobFileException clash =
        assertThrows(
            JobFileException.class,
            () -> JobFileCompiler.using(TestMedia.ffprobe()).compile(JobFileParser.relativeTo(dir).parse(batch, "tracks.yaml")));
    assertEquals(
        List.of("jobs[dub].task: audio/it is already in the package (job 'movie'): add this track beside it with name: it-2,"
            + " or set replace: true to re-encode it"),
        clash.problems().stream().map(Problem::toString).toList());

    // an addition that does not wait for the job writing its package would race it
    String unordered = batch.replace("language: ita, title:", "language: ita, name: it-dub, title:")
        .replace("  - id: subs\n    dependsOn: [movie]\n", "  - id: subs\n");
    JobFileException race =
        assertThrows(
            JobFileException.class,
            () -> JobFileCompiler.using(TestMedia.ffprobe()).compile(JobFileParser.relativeTo(dir).parse(unordered, "tracks.yaml")));
    assertEquals(
        List.of("jobs[subs].dependsOn: job 'movie' writes the package this job adds to: add it to dependsOn, so the tracks are added"
            + " once the package is written"),
        race.problems().stream().map(Problem::toString).toList());

    // both additions wait only for the package: their master merges race, and the lock must keep both
    run(dir, batch.replace("language: ita, title:", "language: ita, name: it-dub, title:"));

    Path out = dir.resolve("out");
    MasterPlaylist master = PlaylistParser.parseMaster(Files.readString(out.resolve("master.m3u8")));
    List<String> uris = master.renditions().stream().map(Rendition::uri).toList();
    assertEquals(List.of("audio/it/playlist.m3u8", "audio/it-dub/playlist.m3u8", "sub/it/playlist.m3u8"), uris);
    Rendition dubbed = master.renditions().get(1);
    assertTrue(dubbed.isDefault(), "default: true takes the default from the source's track");
    assertEquals("Italiano (doppiaggio)", dubbed.name());
    assertEquals(1, master.renditions().stream().filter(r -> r.type() == Rendition.Type.AUDIO && r.isDefault()).count());
    assertFalse(master.renditions().get(2).isDefault(), "subtitles are not switched on for everyone");
    String subtitlePlaylist = Files.readString(out.resolve("sub/it/playlist.m3u8"));
    assertTrue(subtitlePlaylist.contains("#EXTINF:6.000000,\nit.vtt"), "timed to the package: " + subtitlePlaylist);
    master.variants().forEach(v -> {
      assertEquals(java.util.Optional.of("subs"), v.subtitlesGroup(), v.uri());
      assertTrue(v.codecs().contains("mp4a.40.2"), v.codecs().toString());
    });

    assertTrue(Files.exists(out.resolve("audio/it-dub/init.mp4")));
    ProbeResult audio = TestMedia.ffprobe().probe(out.resolve("audio/it-dub/playlist.m3u8"));
    assertEquals("aac", audio.audioStreams().getFirst().header().codecName().orElseThrow());
    String vtt = Files.readString(out.resolve("sub/it/it.vtt"));
    assertTrue(vtt.startsWith("WEBVTT") && vtt.contains("Ciao ciao"), vtt);

    addingToThePackageOnDisk(dir);
  }

  /** What a later batch adding tracks to the package {@link #aDubAndASubtitleFileAreAddedToAPackage} wrote is told. */
  private static void addingToThePackageOnDisk(Path dir) throws Exception {
    String later =
        """
        apiVersion: metopsis/v1
        kind: JobBatch
        jobs:
          - id: again
            task: { type: hls-audio, input: dub.ac3, output: out, language: ita, name: IT-DUB }
        """;
    // a folder in another case is the same folder on Windows and macOS
    assertEquals(
        List.of("jobs[again].task: audio/IT-DUB is already in the package (the package on disk): add this track beside it with"
            + " name: IT-DUB-2, or set replace: true to re-encode it"),
        problemsOf(dir, later));
    assertEquals(List.of(), problemsOf(dir, later.replace("name: IT-DUB }", "name: it-dub, replace: true }")));

    String twice = later + "  - id: twice\n    task: { type: hls-audio, input: dub.ac3, output: out, language: ita, name: it-new }\n";
    twice = twice.replace("name: IT-DUB }", "name: It-New }");
    assertEquals(
        List.of(
            "jobs[again].task: audio/It-New is also added by job 'twice'; give one of them another name (name: ...)",
            "jobs[twice].task: audio/it-new is also added by job 'again'; give one of them another name (name: ...)"),
        problemsOf(dir, twice));

    // a master the merge could not write back faithfully is refused before anything runs
    Path out = dir.resolve("out");
    String written = Files.readString(out.resolve("master.m3u8"));
    try {
      Files.writeString(out.resolve("master.m3u8"), written.replace("#EXT-X-STREAM-INF:", "#EXT-X-I-FRAME-STREAM-INF:URI=\"i.m3u8\","));
      List<String> foreign = problemsOf(dir, later.replace("IT-DUB", "it-3"));
      assertEquals(1, foreign.size(), foreign.toString());
      assertTrue(foreign.getFirst().startsWith("jobs[again].task.output: ") && foreign.getFirst().contains("cannot be extended"), foreign.getFirst());
    } finally {
      Files.writeString(out.resolve("master.m3u8"), written);
    }
  }

  private static List<String> problemsOf(Path dir, String yaml) throws InterruptedException {
    try {
      JobFileCompiler.using(TestMedia.ffprobe()).compile(JobFileParser.relativeTo(dir).parse(yaml, "later.yaml"));
      return List.of();
    } catch (JobFileException e) {
      return e.problems().stream().map(Problem::toString).toList();
    }
  }

  @Test
  void aPackageTakesOnlyThePickedTracks() throws Exception {
    Path dir = Files.createDirectories(TestMedia.workDir().resolve("tracks-picked"));
    // video, Italian AC-3 (audio 1), English AAC (audio 2), Italian SubRip (subtitles 1)
    ExtractIT.multiTrackSource(dir);
    run(
        dir,
        """
        apiVersion: metopsis/v1
        kind: JobBatch
        jobs:
          - id: movie
            task:
              type: hls
              input: movie.mkv
              output: out
              ladder: [360p]
              hardware: { type: cpu, speed: fast }
              segmentDuration: 2s
              video: { track: 1 }
              audio: { tracks: [2] }
              subtitles: { tracks: [1] }
        """);
    MasterPlaylist master = PlaylistParser.parseMaster(Files.readString(dir.resolve("out/master.m3u8")));
    assertEquals(
        List.of("audio/en/playlist.m3u8", "sub/it/playlist.m3u8"),
        master.renditions().stream().map(Rendition::uri).toList(),
        "one job, one pass: the English track and the subtitles, not the Italian audio");
    assertTrue(master.renditions().getFirst().isDefault(), "the only audio track is the default");
    assertFalse(Files.exists(dir.resolve("out/audio/it")));
  }

  @Test
  void anAudioOnlyPackagePlaysFromItsMaster() throws Exception {
    Path dir = Files.createDirectories(TestMedia.workDir().resolve("tracks-audio-only"));
    Files.copy(TestMedia.sample(), dir.resolve("show.mp4"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    run(
        dir,
        """
        apiVersion: metopsis/v1
        kind: JobBatch
        jobs:
          - id: radio
            task: { type: hls, input: show.mp4, output: out, video: false, segmentDuration: 2s }
        """);

    Path out = dir.resolve("out");
    String text = Files.readString(out.resolve("master.m3u8"));
    assertFalse(Files.exists(out.resolve("video")), "no video work");
    assertTrue(text.contains("CODECS=\"mp4a.40.2\""), text);
    ProbeResult probe = TestMedia.ffprobe().probe(out.resolve("master.m3u8"));
    assertTrue(probe.primaryVideo().isEmpty());
    assertFalse(probe.audioStreams().isEmpty());
  }
}
