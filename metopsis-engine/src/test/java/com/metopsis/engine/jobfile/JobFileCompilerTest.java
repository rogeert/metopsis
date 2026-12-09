package com.metopsis.engine.jobfile;

import static com.metopsis.core.media.TestStreams.audio;
import static com.metopsis.core.media.TestStreams.probe;
import static com.metopsis.core.media.TestStreams.video;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.core.probe.ProbeResult;
import com.metopsis.engine.JobGraph;
import com.metopsis.engine.JobId;
import com.metopsis.engine.JobSpec;
import com.metopsis.engine.task.FFmpegTask;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Compiling without FFmpeg: sources are "probed" by a fake that knows their streams. */
class JobFileCompilerTest {

  @TempDir Path dir;
  private final AtomicInteger probes = new AtomicInteger();
  private Map<String, ProbeResult> sources;

  @BeforeEach
  void sources() throws IOException {
    sources =
        Map.of(
            "movie.mkv", probe(Duration.ofMinutes(100), video(1280, 720, "25/1"), audio(1, "eng", true)),
            "dub.ac3", probe(Duration.ofMinutes(100), audio(0, "ita", false)));
    for (String name : sources.keySet()) {
      Files.writeString(dir.resolve(name), "");
    }
  }

  private JobFileCompiler compiler() {
    return JobFileCompiler.using(file -> {
      probes.incrementAndGet();
      return sources.get(file.getFileName().toString());
    });
  }

  private JobFileCompiler.Compilation compile(String jobs) throws InterruptedException {
    return compiler().compile(parse(jobs));
  }

  private JobFile parse(String jobs) {
    return JobFileParser.relativeTo(dir).parse("apiVersion: metopsis/v1\nkind: JobBatch\ngroup: g\njobs:\n" + jobs, "test.yaml");
  }

  /** The command model writes paths with forward slashes, which FFmpeg reads on every system. */
  private static String ffmpegPath(Path path) {
    return path.toString().replace('\\', '/');
  }

  private static JobGraph.Node node(JobFileCompiler.Compilation c, String key) {
    return c.graph().nodes().stream().filter(n -> n.key().equals(key)).findFirst().orElseThrow(() -> new AssertionError("no node " + key));
  }

  @Test
  void aSingleTaskIsOneJobLabelledWithItsKeyAndType() throws InterruptedException {
    JobFileCompiler.Compilation c =
        compile(
            """
              - id: thumbs
                name: Thumbnails
                priority: 70
                labels: { title: movie, job: overridden }
                startAt: 2026-12-10T02:00:00Z
                task: { type: thumbnails, input: movie.mkv, output: thumbs, every: 2.5s, width: 160 }
            """);

    JobGraph.Node thumbs = node(c, "thumbs");
    JobSpec spec = thumbs.spec();
    assertEquals("Thumbnails", spec.name());
    assertEquals(70, spec.priority());
    assertEquals(JobSpec.DEFAULT_POOL, spec.pool());
    assertEquals(Map.of("title", "movie", "job", "thumbs", "type", "thumbnails"), spec.labels(), "job and type are the compiler's");
    assertEquals(Optional.of(Instant.parse("2026-12-10T02:00:00Z")), spec.startAt());
    FFmpegTask task = (FFmpegTask) spec.payload();
    assertEquals(
        List.of("-y", "-i", ffmpegPath(dir.resolve("movie.mkv")), "-map", "0:v:0", "-filter:v", "fps=1/2.5,scale=w=160:h=-2",
            "-q:v", "3", ffmpegPath(dir.resolve("thumbs").resolve("thumb_%05d.jpg"))),
        task.arguments().subList(task.arguments().indexOf("-y"), task.arguments().size()));
    assertEquals(Optional.of(Duration.ofMinutes(100)), task.mediaDuration());
    assertEquals(Set.of("default"), c.pools());
  }

  @Test
  void anHlsJobIsOneJobPerStepAndDependentsWaitForItsMaster() throws InterruptedException {
    JobFileCompiler.Compilation c =
        compile(
            """
              - id: movie
                task: { type: hls, input: movie.mkv, output: out, subtitles: false }
              - id: dub
                dependsOn: [movie]
                task: { type: hls-audio, input: dub.ac3, output: out }
              - id: done
                dependsOn: [dub]
                task: { type: ffmpeg, args: [-version] }
            """);

    Set<String> keys = c.graph().nodes().stream().map(JobGraph.Node::key).collect(Collectors.toSet());
    assertTrue(keys.containsAll(Set.of("movie/master", "dub/master", "done")), keys.toString());
    assertTrue(keys.stream().filter(k -> !k.equals("done")).allMatch(k -> k.startsWith("movie/") || k.startsWith("dub/")), keys.toString());
    assertEquals(Set.of("dub/master"), node(c, "done").dependsOn());
    c.graph().nodes().stream()
        .filter(n -> n.key().startsWith("dub/") && !n.key().equals("dub/master"))
        .forEach(n -> assertEquals(Set.of("movie/master"), n.dependsOn(), n.key() + " starts the plan, so it waits for movie"));
    assertEquals("movie · master", node(c, "movie/master").spec().name());
    assertEquals("hls-audio", node(c, "dub/master").spec().labels().get(JobFileCompiler.TYPE_LABEL));
    assertEquals(Set.of("movie", "dub"), c.plans().keySet());
  }

  @Test
  void problemsAreCollectedWithTheirPaths() {
    JobFileException e =
        assertThrows(
            JobFileException.class,
            () -> compile(
                """
                  - id: missing
                    task: { type: hls, input: nowhere.mkv, output: out }
                  - id: movie
                    task: { type: hls, input: movie.mkv, output: pkg }
                  - id: dub
                    after: [{ group: earlier, job: x }]
                    task: { type: hls-audio, input: dub.ac3, output: pkg }
                """));

    Map<String, String> byPath = e.problems().stream().collect(Collectors.toMap(Problem::path, Problem::message));
    assertTrue(byPath.get("jobs[missing].task.input").contains("does not exist"), byPath.toString());
    assertTrue(byPath.get("jobs[dub].after[0]").startsWith("earlier / x: "), byPath.toString());
    assertTrue(byPath.get("jobs[dub].dependsOn").startsWith("job 'movie' writes the package this job adds to"), byPath.toString());
  }

  @Test
  void anEarlierBatchIsWaitedForByTheEntrySteps() throws InterruptedException {
    JobId earlier = JobId.random();
    JobFile file =
        parse(
            """
              - id: movie
                after: [abc]
                task: { type: hls, input: movie.mkv, output: out }
            """);

    JobFileCompiler.Compilation c = compiler().resolving(after -> earlier).compile(file);

    c.graph().nodes().forEach(n -> assertEquals(n.dependsOn().isEmpty() ? Set.of(earlier) : Set.of(), n.external(), n.key()));
  }

  @Test
  void extractsOfOneSourceProbeItOnce() throws InterruptedException {
    compile(
        """
          - id: audio
            task: { type: extract, input: movie.mkv, stream: 1, output: movie.eac3 }
          - id: video
            task: { type: extract, input: movie.mkv, stream: 0, output: movie.mkv.h264 }
        """);

    assertEquals(1, probes.get());
  }
}
