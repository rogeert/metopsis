package com.metopsis.engine.jobfile;

import static com.metopsis.core.media.TestStreams.audio;
import static com.metopsis.core.media.TestStreams.probe;
import static com.metopsis.core.media.TestStreams.subtitle;
import static com.metopsis.core.media.TestStreams.video;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.core.media.packaging.HlsPlan;
import com.metopsis.core.media.packaging.PackagingStep;
import com.metopsis.core.probe.ProbeResult;
import com.metopsis.engine.JobGraph;
import com.metopsis.engine.task.EncryptSegmentsTask;
import com.metopsis.engine.task.WriteKeyTask;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** {@code encryption: aes-128}: where the key comes from, for a new package and for tracks added to it. */
class EncryptionCompileTest {

  @TempDir Path dir;
  private Map<String, ProbeResult> sources;

  @BeforeEach
  void sources() throws IOException {
    sources =
        Map.of(
            "movie.mkv", probe(Duration.ofMinutes(100), video(1280, 720, "25/1"), audio(1, "eng", true)),
            "dub.ac3", probe(Duration.ofMinutes(100), audio(0, "ita", false)),
            "subs.srt", probe(Duration.ofMinutes(100), subtitle(0, "subrip", "ita", false)));
    for (String name : sources.keySet()) {
      Files.writeString(dir.resolve(name), "");
    }
  }

  private JobFileCompiler compiler() {
    return JobFileCompiler.using(file -> sources.get(file.getFileName().toString()));
  }

  private JobFile parse(String jobs) {
    return JobFileParser.relativeTo(dir).parse("apiVersion: metopsis/v1\nkind: JobBatch\ngroup: g\njobs:\n" + jobs, "test.yaml");
  }

  private static final String MOVIE_AND_DUB =
      """
        - id: movie
          task: { type: hls, input: movie.mkv, output: out, subtitles: false, encryption: aes-128 }
        - id: dub
          dependsOn: [movie]
          task: { type: hls-audio, input: dub.ac3, output: out }
        - id: subs
          dependsOn: [movie]
          task: { type: hls-subtitles, input: subs.srt, output: out }
      """;

  @Test
  void aTrackAddedToAPackageOfTheSameFileUsesItsKey() throws Exception {
    Path keys = dir.resolve("keys");
    JobFileCompiler.Compilation c = compiler().keyStore(keys).compile(parse(MOVIE_AND_DUB));

    HlsPlan movie = c.plans().get("movie");
    var key = movie.request().encryption().orElseThrow();
    assertEquals(keys, key.keyStore());
    assertEquals(Optional.of(key), c.plans().get("dub").request().encryption());
    assertTrue(c.plans().get("subs").request().encryption().isEmpty(), "subtitles stay clear");

    WriteKeyTask make = (WriteKeyTask) node(c.graph(), "movie/key").spec().payload();
    assertFalse(make.existing());
    assertEquals(key.kid(), make.kid());
    WriteKeyTask reuse = (WriteKeyTask) node(c.graph(), "dub/key").spec().payload();
    assertTrue(reuse.existing(), "a track never makes a new key");
    EncryptSegmentsTask encrypt = (EncryptSegmentsTask) node(c.graph(), "dub/encrypt").spec().payload();
    assertEquals(java.util.List.of(dir.resolve("out/audio/it")), encrypt.directories());
    assertTrue(node(c.graph(), "movie/master").dependsOn().contains("movie/encrypt"));
  }

  @Test
  void aTrackAddedToAnEncryptedPackageOnDiskUsesTheKeyItsMasterNames() throws Exception {
    Path out = Files.createDirectories(dir.resolve("out"));
    Files.writeString(
        out.resolve("master.m3u8"),
        """
        #EXTM3U
        #EXT-X-VERSION:7
        #EXT-X-INDEPENDENT-SEGMENTS
        #EXT-X-SESSION-KEY:METHOD=AES-128,URI="metopsis-key:7d0c1f0e-2b8a-4c55-9a0e-1f0f2b3c4d5e"

        #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="English",LANGUAGE="en",DEFAULT=YES,AUTOSELECT=YES,CHANNELS="2",URI="audio/en/playlist.m3u8"

        #EXT-X-STREAM-INF:BANDWIDTH=1000000,CODECS="avc1.64001f,mp4a.40.2",AUDIO="audio"
        video/720p/playlist.m3u8
        """);
    String dub = "  - id: dub\n    task: { type: hls-audio, input: dub.ac3, output: out }\n";

    JobFileCompiler.Compilation c = compiler().keyStore(dir.resolve("keys")).compile(parse(dub));
    assertEquals("7d0c1f0e-2b8a-4c55-9a0e-1f0f2b3c4d5e", c.plans().get("dub").request().encryption().orElseThrow().kid().toString());

    JobFileException noStore = assertThrows(JobFileException.class, () -> compiler().compile(parse(dub)));
    assertTrue(noStore.getMessage().contains("encryption needs a key store"), noStore.getMessage());
  }

  @Test
  void encryptionWithoutAKeyStoreOrWithAnUnknownMethodIsAProblem() {
    JobFileException noStore = assertThrows(JobFileException.class, () -> compiler().compile(parse(MOVIE_AND_DUB)));
    Map<String, String> byPath = noStore.problems().stream().collect(Collectors.toMap(Problem::path, Problem::message));
    assertTrue(byPath.get("jobs[movie].task.encryption").startsWith("needs a key store"), byPath.toString());

    JobFileException method =
        assertThrows(
            JobFileException.class,
            () -> parse("  - id: movie\n    task: { type: hls, input: movie.mkv, output: out, encryption: sample-aes }\n"));
    assertTrue(method.getMessage().contains("aes-128 or none"), method.getMessage());
  }

  @Test
  void aClearPackageHasNoKeySteps() throws Exception {
    JobFileCompiler.Compilation c =
        compiler().keyStore(dir.resolve("keys"))
            .compile(parse("  - id: movie\n    task: { type: hls, input: movie.mkv, output: out, encryption: none }\n"));
    assertTrue(c.plans().get("movie").steps().stream().noneMatch(s -> s instanceof PackagingStep.WriteKey || s instanceof PackagingStep.EncryptSegments));
  }

  private static JobGraph.Node node(JobGraph graph, String key) {
    return graph.nodes().stream().filter(n -> n.key().equals(key)).findFirst().orElseThrow(() -> new AssertionError("no node " + key));
  }
}
