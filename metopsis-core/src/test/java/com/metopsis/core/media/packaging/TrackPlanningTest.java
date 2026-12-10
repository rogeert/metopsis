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
import com.metopsis.core.hls.MasterPlaylist;
import com.metopsis.core.hls.MasterUpdate;
import com.metopsis.core.hls.PlaylistWriter;
import com.metopsis.core.hls.Rendition;
import com.metopsis.core.media.MediaPlanningException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Packages without video, and audio or subtitles added to an existing package. */
class TrackPlanningTest {

  private static final Path DUB = Path.of("/media/in/movie.ita.ac3").toAbsolutePath();
  private static final Path SRT = Path.of("/media/in/movie.ita.srt").toAbsolutePath();
  private static final Path PKG = Path.of("/media/out/movie").toAbsolutePath();

  @Test
  void anAudioOnlyPackageHasOneAudioVariantAndNoVideoWork() {
    HlsPlan plan =
        HlsPlanner.plan(
            probe(Duration.ofMinutes(45), audio(0, "eng", false), audio(1, "ita", true)),
            HlsRequest.of(DUB, PKG).withVideo(false));

    assertTrue(plan.sourceVideo().isEmpty());
    assertTrue(plan.video().isEmpty());
    assertEquals(List.of("encode", "master"), plan.steps().stream().map(PackagingStep::id).toList());
    PackagingStep.Encode encode = assertInstanceOf(PackagingStep.Encode.class, plan.steps().getFirst());
    assertEquals(PackagingStep.Kind.AUDIO, encode.kind(), "no video: the audio does not need the video pool");
    List<String> args = encode.command().toArguments();
    assertFalse(args.contains("-filter_complex"));
    assertFalse(args.contains("-hwaccel"));
    assertTrue(plan.requirements().encoders().contains("aac"));
    assertEquals(
        """
        #EXTM3U
        #EXT-X-VERSION:7
        #EXT-X-INDEPENDENT-SEGMENTS

        #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="English",LANGUAGE="en",DEFAULT=NO,AUTOSELECT=YES,CHANNELS="2",URI="audio/en/playlist.m3u8"
        #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="Italian",LANGUAGE="it",DEFAULT=YES,AUTOSELECT=YES,CHANNELS="2",URI="audio/it/playlist.m3u8"

        #EXT-X-STREAM-INF:BANDWIDTH=128000,AVERAGE-BANDWIDTH=128000,CODECS="mp4a.40.2",AUDIO="audio"
        audio/it/playlist.m3u8
        """,
        PlaylistWriter.write(plan.masterPlaylist().orElseThrow()));
  }

  @Test
  void aPackageTakesExactlyThePickedTracksOfEachKind() {
    var source =
        probe(
            Duration.ofMinutes(45),
            video(1920, 1080, "24/1"),
            audio(1, "ita", true),
            audio(2, "eng", false),
            audio(3, "ita", false),
            subtitle(4, "subrip", "eng", false),
            subtitle(5, "hdmv_pgs_subtitle", "eng", false),
            subtitle(6, "subrip", "ita", true));
    HlsRequest request = HlsRequest.of(DUB, PKG).withPicks(TrackPicks.none().withVideo(1).withAudio(List.of(3, 1)).withSubtitles(List.of(3)));
    HlsPlan plan = HlsPlanner.plan(source, request);
    assertEquals(List.of(1, 3), plan.audio().stream().map(AudioRendition::streamIndex).toList(), "in source order; English left out");
    assertEquals(List.of("it", "it-2"), plan.audio().stream().map(AudioRendition::name).toList());
    assertEquals(List.of(true, false), plan.audio().stream().map(AudioRendition::isDefault).toList(), "the source's default, being picked");
    assertEquals(List.of(6), plan.subtitles().stream().map(SubtitleRendition::streamIndex).toList());
    assertEquals(List.of("it-forced"), plan.subtitles().stream().map(SubtitleRendition::name).toList());

    // without the source's default among the picks, the first picked one is the default
    HlsPlan english = HlsPlanner.plan(source, HlsRequest.of(DUB, PKG).withPicks(TrackPicks.none().withAudio(List.of(2))));
    assertTrue(english.audio().getFirst().isDefault());

    assertEquals(
        "Subtitle track 2 (hdmv_pgs_subtitle) is bitmap-based and cannot become WebVTT",
        assertThrows(MediaPlanningException.class, () -> HlsPlanner.plan(source, request.withPicks(TrackPicks.none().withSubtitles(List.of(2)))))
            .getMessage());
    assertEquals(
        "The source has 1 video track; track 2 does not exist",
        assertThrows(MediaPlanningException.class, () -> HlsPlanner.plan(source, request.withPicks(TrackPicks.none().withVideo(2)))).getMessage());
    assertThrows(IllegalArgumentException.class, () -> HlsRequest.of(DUB, PKG).withVideo(false).withPicks(TrackPicks.none().withVideo(1)));
    assertThrows(IllegalArgumentException.class, () -> new TrackPicks(java.util.OptionalInt.empty(), List.of(1, 1), List.of()));
    assertThrows(
        IllegalArgumentException.class,
        () -> HlsRequest.of(DUB, PKG).withAudio(new AudioSettings(128, 2, 48000, Set.of("ita"))).withPicks(TrackPicks.none().withAudio(List.of(1))),
        "by track or by language, not both");
  }

  @Test
  void aNewPackageNeedsVideoOrAudio() {
    assertThrows(
        IllegalArgumentException.class, () -> HlsRequest.of(SRT, PKG).withContents(Set.of(HlsContent.SUBTITLES)));
    assertThrows(
        MediaPlanningException.class,
        () -> HlsPlanner.plan(probe(Duration.ofMinutes(1), video(640, 360, "25/1")), HlsRequest.of(DUB, PKG).withVideo(false)));
  }

  @Test
  void anAddedDubIsEncodedIntoItsFolderThenMergedIntoTheMaster() {
    HlsRequest request =
        HlsRequest.addTracks(DUB, PKG, HlsContent.AUDIO)
            .withTrackOptions(TrackOptions.defaults().withLanguage("ita").withTitle("Italiano (doppiaggio)").withDefault(true));
    HlsPlan plan = HlsPlanner.plan(probe(Duration.ofMinutes(100), audio(0, null, false)), request);

    assertTrue(plan.masterPlaylist().isEmpty(), "the package's master is merged into, not written");
    assertEquals(List.of("encode", "master"), plan.steps().stream().map(PackagingStep::id).toList());
    PackagingStep.Encode encode = (PackagingStep.Encode) plan.steps().getFirst();
    assertEquals(List.of(PKG.resolve("audio/it")), encode.directories());
    assertEquals(FilePaths.argument(PKG.resolve("audio/it/playlist.m3u8")), encode.command().toArguments().getLast());

    PackagingStep.UpdateMaster update = assertInstanceOf(PackagingStep.UpdateMaster.class, plan.steps().get(1));
    assertEquals(PKG.resolve("master.m3u8"), update.path());
    assertEquals(List.of("encode"), update.dependsOn());
    assertEquals(
        new MasterUpdate(
            Rendition.audio("audio", "Italiano (doppiaggio)", Optional.of("it"), true, 2, "audio/it/playlist.m3u8"),
            List.of("mp4a.40.2"), 128_000, 7),
        update.updates().getFirst());
  }

  @Test
  void aMergedTrackIsDefaultOnlyWhenAsked() {
    HlsPlan plan =
        HlsPlanner.plan(probe(Duration.ofMinutes(100), audio(0, "eng", true)), HlsRequest.addTracks(DUB, PKG, HlsContent.AUDIO));
    MasterUpdate update = ((PackagingStep.UpdateMaster) plan.steps().getLast()).updates().getFirst();
    assertFalse(update.rendition().isDefault(), "the source's default flag does not take over the package");
  }

  @Test
  void aSubtitleFileIsLabelledAndAddedWithItsOwnPlaylist() {
    HlsRequest request =
        HlsRequest.addTracks(SRT, PKG, HlsContent.SUBTITLES).withTrackOptions(TrackOptions.defaults().withLanguage("ita").withForced(true));
    HlsPlan plan = HlsPlanner.plan(probe(null, subtitle(0, "subrip", null, false)), request);

    // the playlist is written by the merge, timed to the package: an .srt has no duration
    assertEquals(List.of("subtitle-it-forced", "master"), plan.steps().stream().map(PackagingStep::id).toList());
    assertEquals(List.of("subtitle-it-forced"), plan.steps().getLast().dependsOn());
    Rendition r = ((PackagingStep.UpdateMaster) plan.steps().getLast()).updates().getFirst().rendition();
    assertEquals("Italian (forced)", r.name());
    assertEquals("sub/it-forced/playlist.m3u8", r.uri());
    assertTrue(r.forced());
    assertTrue(plan.requirements().encoders().contains("webvtt"));
    assertFalse(plan.requirements().encoders().contains("aac"));
  }

  @Test
  void tracksAreChosenByPositionAndOneTrackLabelsNeedOneTrack() {
    var source = probe(Duration.ofMinutes(100), video(1920, 1080, "25/1"), audio(1, "eng", true), audio(2, "ita", false));
    HlsPlan second =
        HlsPlanner.plan(source, HlsRequest.addTracks(DUB, PKG, HlsContent.AUDIO).withTrackOptions(TrackOptions.defaults().withTrack(2)));
    assertEquals(List.of("it"), second.audio().stream().map(AudioRendition::name).toList());
    assertTrue(String.join(" ", ((PackagingStep.Encode) second.steps().getFirst()).command().toArguments()).contains("-map 0:2 "));

    MediaPlanningException both =
        assertThrows(
            MediaPlanningException.class,
            () -> HlsPlanner.plan(source, HlsRequest.addTracks(DUB, PKG, HlsContent.AUDIO).withTrackOptions(TrackOptions.defaults().withName("dub"))));
    assertTrue(both.getMessage().contains("choose one with 'track'"), both.getMessage());
    MediaPlanningException missing =
        assertThrows(
            MediaPlanningException.class,
            () -> HlsPlanner.plan(source, HlsRequest.addTracks(DUB, PKG, HlsContent.AUDIO).withTrackOptions(TrackOptions.defaults().withTrack(3))));
    assertEquals("The source has 2 audio tracks; track 3 does not exist", missing.getMessage());
  }

  /** {@code name:} goes through the same folder rules as language folders (since 2026-12-09): {@code con} → {@code con_}. */
  @Test
  void aTrackNameBecomesASafeFolder() {
    var source = probe(Duration.ofMinutes(100), audio(0, "ita", true));
    HlsPlan con =
        HlsPlanner.plan(source, HlsRequest.addTracks(DUB, PKG, HlsContent.AUDIO).withTrackOptions(TrackOptions.defaults().withName("con")));
    assertTrue(
        String.join(" ", ((PackagingStep.Encode) con.steps().getFirst()).command().toArguments()).contains("audio/con_/"),
        "a Windows device name is never a folder");
  }

  @Test
  void addingSubtitlesFromAFileWithoutTextSubtitlesIsAnError() {
    var pgs = probe(Duration.ofMinutes(100), subtitle(0, "hdmv_pgs_subtitle", "ita", false));
    MediaPlanningException e =
        assertThrows(MediaPlanningException.class, () -> HlsPlanner.plan(pgs, HlsRequest.addTracks(SRT, PKG, HlsContent.SUBTITLES)));
    assertTrue(e.getMessage().startsWith("No text subtitle track"), e.getMessage());
    assertThrows(
        MediaPlanningException.class,
        () -> HlsPlanner.plan(probe(Duration.ofMinutes(1), audio(0, "eng", true)), HlsRequest.addTracks(SRT, PKG, HlsContent.SUBTITLES)));
  }

  @Test
  void theMergeStepExtendsAPackageWrittenByAnotherPlan() throws Exception {
    Path dir = java.nio.file.Files.createTempDirectory("metopsis-merge");
    try {
      HlsPlan movie =
          HlsPlanner.plan(
              probe(Duration.ofMinutes(100), video(1920, 1080, "25/1"), audio(1, "eng", true)),
              HlsRequest.of(DUB, dir).withSubtitles(false));
      MasterPlaylistFiles.write(dir.resolve("master.m3u8"), PlaylistWriter.write(movie.masterPlaylist().orElseThrow()));

      HlsPlan dub =
          HlsPlanner.plan(
              probe(Duration.ofMinutes(100), audio(0, null, false)),
              HlsRequest.addTracks(DUB, dir, HlsContent.AUDIO).withTrackOptions(TrackOptions.defaults().withLanguage("ita")));
      PackagingStep.UpdateMaster step = (PackagingStep.UpdateMaster) dub.steps().getLast();
      MasterPlaylist once = MasterPlaylistFiles.update(step.id(), step.path(), step.updates());
      MasterPlaylist twice = MasterPlaylistFiles.update(step.id(), step.path(), step.updates());

      assertEquals(once, twice, "a rerun replaces the track: the step is idempotent");
      assertEquals(List.of("audio/en/playlist.m3u8", "audio/it/playlist.m3u8"), twice.renditions().stream().map(Rendition::uri).toList());
      assertTrue(twice.renditions().getFirst().isDefault());
      assertEquals(
          PlaylistWriter.write(twice),
          java.nio.file.Files.readString(dir.resolve("master.m3u8")));

      PackagingException missing =
          assertThrows(PackagingException.class, () -> MasterPlaylistFiles.update("master", dir.resolve("none/master.m3u8"), step.updates()));
      assertTrue(missing.getMessage().contains("no HLS package"), missing.getMessage());
    } finally {
      try (var files = java.nio.file.Files.walk(dir)) {
        files.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
      }
    }
  }
}
