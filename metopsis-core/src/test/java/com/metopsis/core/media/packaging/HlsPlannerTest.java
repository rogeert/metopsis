package com.metopsis.core.media.packaging;

import static com.metopsis.core.media.TestStreams.audio;
import static com.metopsis.core.media.TestStreams.probe;
import static com.metopsis.core.media.TestStreams.subtitle;
import static com.metopsis.core.media.TestStreams.video;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.core.command.FilePaths;
import com.metopsis.core.probe.ProbeResult;
import com.metopsis.core.hls.PlaylistWriter;
import com.metopsis.core.media.MediaPlanningException;
import com.metopsis.core.media.VideoCodec;
import com.metopsis.core.media.hardware.HardwareProfile;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class HlsPlannerTest {

  // Absolute on the running OS ("C:\media\..." on Windows), as HlsRequest normalizes them.
  private static final Path SRC = Path.of("/media/in/movie.mkv").toAbsolutePath();
  private static final Path OUT = Path.of("/media/out/movie").toAbsolutePath();

  private static ProbeResult movie() {
    return probe(
        Duration.ofMinutes(100),
        video(1920, 1080, "24000/1001"),
        audio(1, "eng", false),
        audio(2, "ita", true),
        subtitle(3, "subrip", "ita", false),
        subtitle(4, "hdmv_pgs_subtitle", "eng", false),
        subtitle(5, "ass", "ita", true));
  }

  @Test
  void singlePassDecodesOnceAndMapsEveryRendition() {
    HlsPlan plan = HlsPlanner.plan(movie(), HlsRequest.of(SRC, OUT));

    assertEquals(
        List.of("encode", "subtitle-it", "playlist-it", "subtitle-it-forced", "playlist-it-forced", "master"),
        plan.steps().stream().map(PackagingStep::id).toList());

    PackagingStep.Encode encode = assertInstanceOf(PackagingStep.Encode.class, plan.steps().getFirst());
    List<String> args = encode.command().toArguments();
    String graph = args.get(args.indexOf("-filter_complex") + 1);
    assertEquals(
        "[0:0]split=4[s0][s1][s2][s3];"
            + "[s0]scale=w=1920:h=1080,format=yuv420p,setsar=1[v0];"
            + "[s1]scale=w=1280:h=720,format=yuv420p,setsar=1[v1];"
            + "[s2]scale=w=852:h=480,format=yuv420p,setsar=1[v2];"
            + "[s3]scale=w=640:h=360,format=yuv420p,setsar=1[v3]",
        graph);
    assertFalse(args.contains("-var_stream_map"));
    String line = String.join(" ", args);
    // one HLS output per rendition, in plan order: 4 video, then the audio tracks
    assertEquals(
        List.of("video/1080p", "video/720p", "video/480p", "video/360p", "audio/en", "audio/it").stream()
            .map(d -> FilePaths.argument(OUT.resolve(d).resolve("playlist.m3u8")))
            .toList(),
        args.stream().filter(a -> a.endsWith("playlist.m3u8")).toList());
    assertTrue(line.contains("-map [v1] -c:v libx264 -preset medium -profile:v high -forced-idr 1"), line);
    assertTrue(line.contains("-b:v:0 5000k -maxrate:v:0 5500k -bufsize:v:0 8250k -level:v:0 4.0"), line);
    assertTrue(line.contains("-g:v 144 -force_key_frames:v expr:gte(t,n_forced*6)"), line);
    assertTrue(line.contains("-map 0:1 -c:a aac"), line);
    assertTrue(line.contains(
        "-hls_segment_type fmp4 -hls_fmp4_init_filename init.mp4 -hls_segment_filename "
            + FilePaths.argument(OUT.resolve("audio/it/segment_%05d.m4s"))), line);
    assertEquals(6, args.stream().filter("-hls_fmp4_init_filename"::equals).count());
    assertEquals(List.of(OUT.resolve("video/1080p"), OUT.resolve("video/720p"), OUT.resolve("video/480p"),
        OUT.resolve("video/360p"), OUT.resolve("audio/en"), OUT.resolve("audio/it")), encode.directories());
  }

  @Test
  void relativePathsBecomeAbsoluteSoSegmentsAndPlaylistsAgree() {
    HlsRequest request = HlsRequest.of(Path.of("in/../in/movie.mkv"), Path.of("out/movie"));
    assertEquals(Path.of("in/movie.mkv").toAbsolutePath(), request.source());
    assertEquals(Path.of("out/movie").toAbsolutePath(), request.outputDirectory());

    List<String> args =
        ((PackagingStep.Encode) HlsPlanner.plan(movie(), request).steps().getFirst()).command().toArguments();
    Path dir = request.outputDirectory().resolve("audio/it");
    assertEquals(FilePaths.argument(dir.resolve("segment_%05d.m4s")), args.get(args.lastIndexOf("-hls_segment_filename") + 1));
    assertEquals(FilePaths.argument(dir.resolve("playlist.m3u8")), args.getLast());
  }

  @Test
  void masterPlaylistIsWrittenFromThePlan() {
    HlsPlan plan = HlsPlanner.plan(movie(), HlsRequest.of(SRC, OUT));
    String master = PlaylistWriter.write(plan.masterPlaylist().orElseThrow());

    assertTrue(master.contains(
        "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"audio\",NAME=\"Italian\",LANGUAGE=\"it\",DEFAULT=YES,AUTOSELECT=YES,CHANNELS=\"2\",URI=\"audio/it/playlist.m3u8\""),
        master);
    assertTrue(master.contains("NAME=\"English\",LANGUAGE=\"en\",DEFAULT=NO"), master);
    assertTrue(master.contains("NAME=\"Italian (forced)\",LANGUAGE=\"it\",DEFAULT=NO,AUTOSELECT=YES,FORCED=YES"), master);
    assertTrue(master.contains(
        "#EXT-X-STREAM-INF:BANDWIDTH=5628000,AVERAGE-BANDWIDTH=5128000,CODECS=\"avc1.640028,mp4a.40.2\",RESOLUTION=1920x1080,FRAME-RATE=23.976,AUDIO=\"audio\",SUBTITLES=\"subs\"\nvideo/1080p/playlist.m3u8"),
        master);
    assertEquals(4, plan.masterPlaylist().orElseThrow().variants().size());
    assertEquals(List.of("master"), plan.steps().stream().filter(s -> s.dependsOn().size() == 5).map(PackagingStep::id).toList());
  }

  @Test
  void bitmapSubtitlesAreSkippedWithAWarning() {
    HlsPlan plan = HlsPlanner.plan(movie(), HlsRequest.of(SRC, OUT));
    assertEquals(2, plan.subtitles().size());
    assertEquals(1, plan.warnings().size());
    assertTrue(plan.warnings().getFirst().contains("hdmv_pgs_subtitle"));
  }

  @Test
  void perRenditionStrategyProducesIndependentSteps() {
    HlsPlan plan =
        HlsPlanner.plan(movie(), HlsRequest.of(SRC, OUT).withStrategy(PackagingStrategy.PER_RENDITION).withSubtitles(false));
    assertEquals(
        List.of("video-1080p", "video-720p", "video-480p", "video-360p", "audio-en", "audio-it", "master"),
        plan.steps().stream().map(PackagingStep::id).toList());
    plan.steps().stream().filter(s -> !s.id().equals("master")).forEach(s -> assertTrue(s.dependsOn().isEmpty()));

    PackagingStep.Encode v720 = (PackagingStep.Encode) plan.steps().get(1);
    List<String> args = v720.command().toArguments();
    assertEquals("[0:0]scale=w=1280:h=720,format=yuv420p,setsar=1[v]", args.get(args.indexOf("-filter_complex") + 1));
    assertFalse(args.contains("-c:a"), "explicit mapping: the video step carries no audio");
    assertFalse(args.contains("-var_stream_map"));
    assertEquals("[v]", args.get(args.indexOf("-map") + 1));
    assertTrue(String.join(" ", args).contains("-hls_fmp4_init_filename init.mp4 -hls_segment_filename "
        + FilePaths.argument(OUT.resolve("video/720p/segment_%05d.m4s"))));
    assertEquals(FilePaths.argument(OUT.resolve("video/720p/playlist.m3u8")), args.getLast());
  }

  @Test
  void audioLanguageFilter() {
    HlsPlan plan =
        HlsPlanner.plan(movie(), HlsRequest.of(SRC, OUT).withAudio(AudioSettings.defaults().withLanguages("it")));
    assertEquals(List.of("it"), plan.audio().stream().map(AudioRendition::name).toList());
    assertTrue(plan.audio().getFirst().isDefault());
  }

  @Test
  void nvencKeepsFramesOnTheGpu() {
    HlsPlan plan =
        HlsPlanner.plan(movie(), HlsRequest.of(SRC, OUT).withHardware(HardwareProfile.nvenc()).withCodec(VideoCodec.HEVC));
    List<String> args = ((PackagingStep.Encode) plan.steps().getFirst()).command().toArguments();
    String line = String.join(" ", args);
    assertTrue(line.contains("-hwaccel cuda -hwaccel_device 0 -hwaccel_output_format cuda -i " + FilePaths.argument(SRC)), line);
    assertTrue(line.contains("[s0]scale_cuda=w=1920:h=1080:format=nv12,setsar=1[v0]"), line);
    assertTrue(line.contains("-c:v hevc_nvenc"), line);
    assertTrue(line.contains("-tag:v hvc1"), line);
    assertFalse(line.contains("-pix_fmt"), line);
    assertFalse(line.contains("-level"), line); // nvenc HEVC level left to the encoder
    assertEquals(Set.of("hevc_nvenc", "aac", "webvtt"), plan.requirements().encoders());
    assertTrue(plan.requirements().filters().contains("scale_cuda"));
    assertTrue(plan.masterPlaylist().orElseThrow().variants().getFirst().codecs().contains("hvc1.1.6.L120.B0"));
  }

  @Test
  void interlacedSourceIsDeinterlacedOnceBeforeTheSplit() {
    ProbeResult tv = probe(Duration.ofMinutes(30), video(1920, 1080, "25/1", null, null, "tt"), audio(1, "ita", true));
    HlsPlan plan = HlsPlanner.plan(tv, HlsRequest.of(SRC, OUT));
    List<String> args = ((PackagingStep.Encode) plan.steps().getFirst()).command().toArguments();
    assertTrue(args.get(args.indexOf("-filter_complex") + 1).startsWith("[0:0]bwdif=mode=send_frame,split=4"));
  }

  @Test
  void hdrIsToneMappedOnCpuAndRefusedOnGpuProfiles() {
    ProbeResult hdr = probe(Duration.ofMinutes(30), video(3840, 2160, "24/1", null, "smpte2084", "progressive"));
    HlsPlan cpu = HlsPlanner.plan(hdr, HlsRequest.of(SRC, OUT));
    List<String> args = ((PackagingStep.Encode) cpu.steps().getFirst()).command().toArguments();
    assertTrue(args.get(args.indexOf("-filter_complex") + 1).contains("tonemap=tonemap=hable"));
    assertTrue(cpu.requirements().filters().contains("zscale"));

    MediaPlanningException e =
        assertThrows(MediaPlanningException.class,
            () -> HlsPlanner.plan(hdr, HlsRequest.of(SRC, OUT).withHardware(HardwareProfile.vaapi())));
    assertTrue(e.getMessage().contains("cpu"));
  }

  @Test
  void videoOnlySourceHasNoAudioGroup() {
    HlsPlan plan = HlsPlanner.plan(probe(Duration.ofSeconds(10), video(640, 360, "25/1")), HlsRequest.of(SRC, OUT));
    assertTrue(plan.masterPlaylist().orElseThrow().variants().getFirst().audioGroup().isEmpty());
    assertEquals(List.of("avc1.64001E"), plan.masterPlaylist().orElseThrow().variants().getFirst().codecs());
    assertFalse(String.join(" ", ((PackagingStep.Encode) plan.steps().getFirst()).command().toArguments()).contains("-c:a"));
  }

  @Test
  void folderNamesAreUniqueAndTracksWithoutALanguageAreNumbered() {
    ProbeResult p =
        probe(
            Duration.ofMinutes(10),
            video(1280, 720, "25/1"),
            audio(1, "ita", true),
            audio(2, "ita", false),
            audio(3, null, false),
            audio(4, "zxx", false),
            audio(5, "haw", false),
            subtitle(6, "subrip", "ita", false),
            subtitle(7, "subrip", "ita", true),
            subtitle(8, "subrip", "ita", true));
    HlsPlan plan = HlsPlanner.plan(p, HlsRequest.of(SRC, OUT));
    assertEquals(List.of("it", "it-2", "3", "4", "haw"), plan.audio().stream().map(AudioRendition::name).toList());
    assertEquals(List.of("it", "it-forced", "it-forced-2"), plan.subtitles().stream().map(SubtitleRendition::name).toList());
    assertTrue(PlaylistWriter.write(plan.masterPlaylist().orElseThrow()).contains("URI=\"sub/it-forced-2/playlist.m3u8\""));
  }

  @Test
  void mpegTsHasNoInitSegment() {
    HlsPlan plan = HlsPlanner.plan(movie(), HlsRequest.of(SRC, OUT).withSegmentFormat(SegmentFormat.MPEG_TS));
    List<String> args = ((PackagingStep.Encode) plan.steps().getFirst()).command().toArguments();
    assertFalse(args.contains("-hls_fmp4_init_filename"));
    assertTrue(args.contains(FilePaths.argument(OUT.resolve("video/720p/segment_%05d.ts"))), String.join(" ", args));
  }

  @Test
  void anAudioRenditionIsExactlyOneHlsOutput() {
    HlsPlan plan =
        HlsPlanner.plan(movie(), HlsRequest.of(SRC, OUT).withStrategy(PackagingStrategy.PER_RENDITION).withSubtitles(false));
    PackagingStep.Encode italian =
        (PackagingStep.Encode) plan.steps().stream().filter(s -> s.id().equals("audio-it")).findFirst().orElseThrow();
    Path dir = OUT.resolve("audio/it");
    List<String> args = italian.command().toArguments();
    assertEquals(
        List.of("-map", "0:2", "-c:a", "aac", "-b:a", "128k", "-ac", "2", "-ar", "48000",
            "-f", "hls", "-hls_time", "6", "-hls_playlist_type", "vod", "-hls_flags", "independent_segments",
            "-hls_segment_type", "fmp4", "-hls_fmp4_init_filename", "init.mp4",
            "-hls_segment_filename", FilePaths.argument(dir.resolve("segment_%05d.m4s")),
            FilePaths.argument(dir.resolve("playlist.m3u8"))),
        args.subList(args.indexOf("-map"), args.size()));
    assertEquals(List.of(dir), italian.directories());
  }

  @Test
  void mpegTsIsH264Only() {
    assertThrows(IllegalArgumentException.class,
        () -> HlsRequest.of(SRC, OUT).withCodec(VideoCodec.HEVC).withSegmentFormat(SegmentFormat.MPEG_TS));
  }
}
