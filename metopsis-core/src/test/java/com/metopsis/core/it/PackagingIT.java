package com.metopsis.core.it;

import com.metopsis.core.testing.TestMedia;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.core.command.FFmpegCommand;
import com.metopsis.core.command.Input;
import com.metopsis.core.command.Output;
import com.metopsis.core.command.StreamSpecifier;
import com.metopsis.core.probe.ProbeResult;
import com.metopsis.core.media.EncoderSpeed;
import com.metopsis.core.media.hardware.Cpu;
import com.metopsis.core.media.packaging.HlsPackager;
import com.metopsis.core.media.packaging.HlsPlan;
import com.metopsis.core.media.packaging.HlsPlanner;
import com.metopsis.core.media.packaging.HlsRequest;
import com.metopsis.core.media.packaging.PackagingListener;
import com.metopsis.core.media.packaging.PackagingStep;
import com.metopsis.core.media.packaging.PackagingStrategy;
import com.metopsis.core.media.packaging.SegmentFormat;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class PackagingIT {

  private static Path source;

  /** 12 s, 1280x720@25, Italian (default) + English audio, Italian SRT subtitles, in Matroska. */
  private static synchronized Path multiTrackSource() throws Exception {
    if (source == null) {
      Path dir = TestMedia.workDir();
      Path srt = dir.resolve("it.srt");
      Files.writeString(srt, "1\n00:00:01,000 --> 00:00:03,000\nCiao, mondo\n\n2\n00:00:05,000 --> 00:00:07,000\nArrivederci\n");
      Path target = dir.resolve("multitrack.mkv");
      TestMedia.ffmpeg()
          .run(
              FFmpegCommand.create()
                  .global(g -> g.withOverwrite(true))
                  .input(Input.lavfi("testsrc2=size=1280x720:rate=25:duration=12"))
                  .input(Input.lavfi("sine=frequency=440:sample_rate=48000:duration=12"))
                  .input(Input.lavfi("sine=frequency=660:sample_rate=48000:duration=12"))
                  .input(Input.of(srt))
                  .output(
                      Output.to(target)
                          .map(StreamSpecifier.input(0))
                          .map(StreamSpecifier.input(1))
                          .map(StreamSpecifier.input(2))
                          .map(StreamSpecifier.input(3))
                          .videoCodec("libx264")
                          .option("-preset", "ultrafast")
                          .pixelFormat("yuv420p")
                          .audioCodec("aac")
                          .subtitleCodec("srt")
                          .option("-metadata:s:a:0", "language=ita")
                          .option("-metadata:s:a:1", "language=eng")
                          .option("-disposition:a:0", "default")
                          .option("-disposition:a:1", "0")
                          .option("-metadata:s:s:0", "language=ita")))
          .orThrow();
      source = target;
    }
    return source;
  }

  private static HlsPlan plan(Path out, PackagingStrategy strategy) throws Exception {
    ProbeResult probe = TestMedia.ffprobe().probe(multiTrackSource());
    return HlsPlanner.plan(
        probe,
        HlsRequest.of(multiTrackSource(), out)
            .withHardware(new Cpu(EncoderSpeed.FAST))
            .withSegmentDuration(Duration.ofSeconds(4))
            .withStrategy(strategy));
  }

  @Test
  void singlePassProducesAPlayableLadder() throws Exception {
    Path out = TestMedia.workDir().resolve("hls-single");
    HlsPlan plan = plan(out, PackagingStrategy.SINGLE_PASS);
    List<String> started = new CopyOnWriteArrayList<>();

    Path master =
        HlsPackager.of(TestMedia.ffmpeg())
            .run(plan, new PackagingListener() {
              @Override
              public void stepStarted(PackagingStep step) {
                started.add(step.id());
              }
            });

    assertEquals(List.of("encode", "subtitle-it", "playlist-it", "master"), started);
    String text = Files.readString(master);
    assertTrue(text.contains("RESOLUTION=1280x720"), text);
    assertTrue(text.contains("RESOLUTION=640x360"), text);
    assertFalse(text.contains("1920x1080"), "must never upscale: " + text);
    assertTrue(text.contains("LANGUAGE=\"it\",DEFAULT=YES"), text);
    assertTrue(text.contains("TYPE=SUBTITLES"), text);

    // the original metopsis layout: video/<quality>, audio/<iso 639-1>, sub/<iso 639-1>
    for (String rendition : List.of("video/720p", "video/480p", "video/360p", "audio/it", "audio/en")) {
      Path dir = out.resolve(rendition);
      String playlist = Files.readString(dir.resolve("playlist.m3u8"));
      assertTrue(playlist.contains("#EXT-X-ENDLIST"), rendition);
      assertTrue(playlist.contains("#EXT-X-MAP:URI=\"init.mp4\""), playlist);
      assertTrue(playlist.contains("segment_00000.m4s"), playlist);
      assertTrue(Files.exists(dir.resolve("init.mp4")), rendition);
      assertTrue(Files.exists(dir.resolve("segment_00000.m4s")), rendition);
    }
    assertTrue(text.contains("URI=\"audio/it/playlist.m3u8\""), text);
    assertTrue(text.contains("\nvideo/720p/playlist.m3u8"), text);
    String vtt = Files.readString(out.resolve("sub/it/it.vtt"));
    assertTrue(Files.readString(out.resolve("sub/it/playlist.m3u8")).contains("it.vtt"));
    assertTrue(vtt.startsWith("WEBVTT") && vtt.contains("Ciao, mondo"), vtt);

    // ffprobe can open the variant playlist: segments and init segment are consistent
    ProbeResult variant = TestMedia.ffprobe().probe(out.resolve("video/480p/playlist.m3u8"));
    assertEquals(852, variant.primaryVideo().orElseThrow().width());

    assertSegmentsAligned(out, List.of("video/720p", "video/480p", "video/360p"));
  }

  @Test
  void perRenditionProducesTheSameLayout() throws Exception {
    Path single = TestMedia.workDir().resolve("hls-single-layout");
    Path perRendition = TestMedia.workDir().resolve("hls-per-rendition");
    HlsPackager packager = HlsPackager.of(TestMedia.ffmpeg());
    packager.run(plan(single, PackagingStrategy.SINGLE_PASS));
    packager.run(plan(perRendition, PackagingStrategy.PER_RENDITION));

    assertEquals(playlistFiles(single), playlistFiles(perRendition));
    assertEquals(
        Files.readString(single.resolve("master.m3u8")),
        Files.readString(perRendition.resolve("master.m3u8")));
    assertSegmentsAligned(perRendition, List.of("video/720p", "video/480p", "video/360p"));
  }

  @Test
  void mpegTsHasNoInitSegment() throws Exception {
    Path out = TestMedia.workDir().resolve("hls-ts");
    ProbeResult probe = TestMedia.ffprobe().probe(multiTrackSource());
    HlsPlan plan =
        HlsPlanner.plan(
            probe,
            HlsRequest.of(multiTrackSource(), out)
                .withHardware(new Cpu(EncoderSpeed.FAST))
                .withSegmentDuration(Duration.ofSeconds(4))
                .withSegmentFormat(SegmentFormat.MPEG_TS)
                .withSubtitles(false));
    HlsPackager.of(TestMedia.ffmpeg()).run(plan);
    for (String rendition : List.of("video/720p", "audio/it")) {
      Path dir = out.resolve(rendition);
      String playlist = Files.readString(dir.resolve("playlist.m3u8"));
      assertFalse(playlist.contains("#EXT-X-MAP"), playlist);
      assertTrue(playlist.contains("\nsegment_00000.ts\n"), playlist);
      assertTrue(Files.exists(dir.resolve("segment_00000.ts")), rendition);
      assertFalse(Files.exists(dir.resolve("init.mp4")), rendition);
    }
  }

  /** Every rendition must cut segments at the same timestamps, or ABR switching glitches. */
  private static void assertSegmentsAligned(Path out, List<String> renditions) throws IOException {
    List<String> reference = null;
    for (String r : renditions) {
      List<String> durations =
          Files.readAllLines(out.resolve(r).resolve("playlist.m3u8")).stream()
              .filter(l -> l.startsWith("#EXTINF:"))
              .toList();
      assertTrue(durations.size() >= 3, r + " has " + durations);
      if (reference == null) {
        reference = durations;
      } else {
        assertEquals(reference, durations, "segment boundaries of " + r);
      }
    }
  }

  private static Set<String> playlistFiles(Path root) throws IOException {
    try (Stream<Path> files = Files.walk(root)) {
      return files
          .filter(p -> p.toString().endsWith(".m3u8") || p.toString().endsWith(".vtt"))
          .map(p -> root.relativize(p).toString())
          .collect(Collectors.toCollection(TreeSet::new));
    }
  }
}
