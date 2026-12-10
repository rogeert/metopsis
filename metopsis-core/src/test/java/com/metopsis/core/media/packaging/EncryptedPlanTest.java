package com.metopsis.core.media.packaging;

import static com.metopsis.core.media.TestStreams.audio;
import static com.metopsis.core.media.TestStreams.probe;
import static com.metopsis.core.media.TestStreams.subtitle;
import static com.metopsis.core.media.TestStreams.video;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.core.command.FilePaths;
import com.metopsis.core.hls.PlaylistWriter;
import com.metopsis.core.probe.ProbeResult;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** What encryption changes in a plan: a key step, clear staging folders, an encrypt step, a session key. */
class EncryptedPlanTest {

  private static final Path SRC = Path.of("/media/in/movie.mkv").toAbsolutePath();
  private static final Path OUT = Path.of("/media/out/movie").toAbsolutePath();
  private static final Path KEYS = Path.of("/media/keys").toAbsolutePath();
  private static final HlsEncryption ENCRYPTION = new HlsEncryption(UUID.fromString("7d0c1f0e-2b8a-4c55-9a0e-1f0f2b3c4d5e"), KEYS);

  private static ProbeResult movie() {
    return probe(
        Duration.ofMinutes(100), video(1920, 1080, "25/1"), audio(1, "ita", true), audio(2, "eng", false), subtitle(3, "subrip", "ita", false));
  }

  @Test
  void theKeyComesFirstAndTheEncryptionAfterEveryEncode() {
    HlsPlan plan =
        HlsPlanner.plan(movie(), HlsRequest.of(SRC, OUT).withStrategy(PackagingStrategy.PER_RENDITION).withEncryption(ENCRYPTION));

    List<String> ids = plan.steps().stream().map(PackagingStep::id).toList();
    assertEquals(
        List.of("key", "video-1080p", "video-720p", "video-480p", "video-360p", "audio-it", "audio-en", "encrypt", "subtitle-it", "playlist-it", "master"),
        ids);
    PackagingStep.WriteKey key = assertInstanceOf(PackagingStep.WriteKey.class, plan.steps().getFirst());
    assertFalse(key.existing());
    assertEquals(ENCRYPTION, key.encryption());
    for (PackagingStep step : plan.steps()) {
      if (step instanceof PackagingStep.Encode e && e.kind() != PackagingStep.Kind.SUBTITLES) {
        assertEquals(List.of("key"), e.dependsOn(), e.id());
      }
    }
    PackagingStep.EncryptSegments encrypt =
        (PackagingStep.EncryptSegments) plan.steps().stream().filter(s -> s.id().equals("encrypt")).findFirst().orElseThrow();
    assertEquals(List.of("key", "video-1080p", "video-720p", "video-480p", "video-360p", "audio-it", "audio-en"), encrypt.dependsOn());
    assertEquals(
        List.of("video/1080p", "video/720p", "video/480p", "video/360p", "audio/it", "audio/en").stream().map(OUT::resolve).toList(),
        encrypt.directories());
    assertTrue(plan.steps().getLast().dependsOn().contains("encrypt"));
  }

  @Test
  void ffmpegWritesTheMediaInTheClearFolderAndNeverSeesTheKey() {
    HlsPlan plan = HlsPlanner.plan(movie(), HlsRequest.of(SRC, OUT).withSubtitles(false).withEncryption(ENCRYPTION));
    PackagingStep.Encode encode = (PackagingStep.Encode) plan.steps().get(1);
    List<String> args = encode.command().toArguments();
    Path clear = OUT.resolve("audio/en/.clear"); // the last output
    assertEquals(
        List.of("-f", "hls", "-hls_time", "6", "-hls_playlist_type", "vod", "-hls_flags", "independent_segments",
            "-hls_segment_type", "fmp4", "-hls_fmp4_init_filename", "init.mp4",
            "-hls_segment_filename", FilePaths.argument(clear.resolve("segment_%05d.m4s")),
            FilePaths.argument(clear.resolve("playlist.m3u8"))),
        args.subList(args.size() - 15, args.size()));
    assertTrue(encode.directories().contains(OUT.resolve("video/720p/.clear")), encode.directories().toString());
    String line = String.join(" ", args);
    assertFalse(line.contains("hls_key") || line.contains("hls_enc") || line.contains(KEYS.getFileName().toString()), line);
  }

  @Test
  void theMasterAnnouncesTheKeyAndSubtitlesStayClear() {
    HlsPlan plan = HlsPlanner.plan(movie(), HlsRequest.of(SRC, OUT).withEncryption(ENCRYPTION));
    String master = PlaylistWriter.write(plan.masterPlaylist().orElseThrow());
    assertTrue(
        master.startsWith(
            "#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-INDEPENDENT-SEGMENTS\n"
                + "#EXT-X-SESSION-KEY:METHOD=AES-128,URI=\"metopsis-key:7d0c1f0e-2b8a-4c55-9a0e-1f0f2b3c4d5e\"\n"),
        master);
    PackagingStep.Encode subtitles =
        (PackagingStep.Encode) plan.steps().stream().filter(s -> s.id().equals("subtitle-it")).findFirst().orElseThrow();
    assertEquals(List.of(), subtitles.dependsOn());
    assertFalse(String.join(" ", subtitles.command().toArguments()).contains(".clear"));
  }

  @Test
  void anAudioTrackAddedToAnEncryptedPackageUsesItsKey() {
    HlsPlan plan =
        HlsPlanner.plan(
            probe(Duration.ofMinutes(100), audio(0, "eng", true)),
            HlsRequest.addTracks(SRC, OUT, HlsContent.AUDIO).withEncryption(ENCRYPTION));
    assertEquals(List.of("key", "encode", "encrypt", "master"), plan.steps().stream().map(PackagingStep::id).toList());
    assertTrue(((PackagingStep.WriteKey) plan.steps().getFirst()).existing(), "a merge never makes a new key");
  }

  @Test
  void addedSubtitlesNeedNoKey() {
    HlsPlan plan =
        HlsPlanner.plan(
            probe(Duration.ofMinutes(100), subtitle(0, "subrip", "ita", false)),
            HlsRequest.addTracks(SRC, OUT, HlsContent.SUBTITLES).withEncryption(ENCRYPTION));
    assertEquals(List.of("subtitle-it", "master"), plan.steps().stream().map(PackagingStep::id).toList());
  }
}
