package com.metopsis.core.media.packaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.core.hls.MasterPlaylist;
import com.metopsis.core.hls.MasterUpdate;
import com.metopsis.core.hls.PlaylistParser;
import com.metopsis.core.hls.PlaylistWriter;
import com.metopsis.core.hls.Rendition;
import com.metopsis.core.hls.VariantStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MasterPlaylistFilesTest {

  @TempDir Path dir;

  private static MasterPlaylist videoOnly() {
    return new MasterPlaylist(
        7,
        true,
        List.of(),
        List.of(
            new VariantStream(
                "video/720p/playlist.m3u8", 3_000_000, OptionalLong.empty(), List.of("avc1.64001f"), Optional.empty(),
                OptionalDouble.empty(), Optional.empty(), Optional.empty())));
  }

  private static MasterUpdate audio(String language) {
    Rendition r = Rendition.audio("audio", language, Optional.of(language), false, 2, "audio/" + language + "/playlist.m3u8");
    return new MasterUpdate(r, List.of("mp4a.40.2"), 128_000, 7);
  }

  @Test
  void jobsMergingAtTheSameMomentAllKeepTheirTrack() throws Exception {
    Path master = dir.resolve("master.m3u8");
    MasterPlaylistFiles.replace("master", master, PlaylistWriter.write(videoOnly()));
    List<String> languages = List.of("it", "en", "fr", "de", "es", "pt", "ja", "ko");
    CyclicBarrier start = new CyclicBarrier(languages.size());
    try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
      List<Future<?>> merges = new ArrayList<>();
      for (String language : languages) {
        merges.add(
            pool.submit(() -> {
              start.await(10, TimeUnit.SECONDS);
              return MasterPlaylistFiles.update("master", master, List.of(audio(language)));
            }));
      }
      for (Future<?> merge : merges) {
        merge.get(30, TimeUnit.SECONDS);
      }
    }
    MasterPlaylist merged = PlaylistParser.parseMaster(Files.readString(master));
    assertEquals(
        Set.copyOf(languages),
        merged.renditions().stream().map(r -> r.language().orElseThrow()).collect(Collectors.toSet()),
        "a merge that read the master before another wrote it would drop that one's track");
    assertEquals(1, merged.renditions().stream().filter(Rendition::isDefault).count());
  }

  @Test
  void replaceWritesTheWholeMasterAndCreatesItsFolder() throws Exception {
    Path master = dir.resolve("movie/master.m3u8");
    String text = PlaylistWriter.write(videoOnly());
    MasterPlaylistFiles.replace("master", master, text);
    assertEquals(text, Files.readString(master));
    try (var files = Files.list(master.getParent())) {
      assertEquals(
          Set.of("master.m3u8", ".master.m3u8.lock"),
          files.map(p -> p.getFileName().toString()).collect(Collectors.toSet()),
          "no temporary file is left");
    }
  }

  @Test
  void aMasterThatCannotBeExtendedIsLeftAlone() throws Exception {
    Path master = dir.resolve("master.m3u8");
    String foreign = "#EXTM3U\n#EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=1,URI=\"i.m3u8\"\n";
    Files.writeString(master, foreign);
    PackagingException e =
        assertThrows(PackagingException.class, () -> MasterPlaylistFiles.update("master", master, List.of(audio("it"))));
    assertTrue(e.getMessage().contains("cannot be extended"), e.getMessage());
    assertEquals(foreign, Files.readString(master));
  }
}
