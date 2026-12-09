package com.metopsis.core.media.packaging;

import static com.metopsis.core.media.TestStreams.audio;
import static com.metopsis.core.media.TestStreams.probe;
import static com.metopsis.core.media.TestStreams.subtitle;
import static com.metopsis.core.media.TestStreams.video;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.core.media.MediaPlanningException;
import com.metopsis.core.probe.ProbeResult;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TrackSelectorTest {

  private static final Path SOURCE = Path.of("/media/in/movie.mkv").toAbsolutePath();
  private static final Path OUT = Path.of("/media/out/movie").toAbsolutePath();
  private static final ProbeResult MOVIE =
      probe(
          Duration.ofMinutes(100),
          video(1920, 1080, "25/1"),
          audio(1, "eng", false),
          audio(2, "ita", true),
          audio(3, "ita", false),
          subtitle(4, "subrip", "ita", false),
          subtitle(5, "hdmv_pgs_subtitle", "eng", false));

  private static List<AudioRendition> audioOf(HlsRequest request, List<String> warnings) {
    return new AudioSelector(request, warnings).select(MOVIE);
  }

  @Test
  void audioKeepsEveryTrackWithUniqueFoldersAndTheSourceDefault() {
    List<AudioRendition> renditions = audioOf(HlsRequest.of(SOURCE, OUT), new ArrayList<>());

    assertEquals(List.of("en", "it", "it-2"), renditions.stream().map(AudioRendition::name).toList());
    assertEquals(List.of(1, 2, 3), renditions.stream().map(AudioRendition::streamIndex).toList());
    assertEquals(List.of("English", "Italian", "Italian 2"), renditions.stream().map(AudioRendition::displayName).toList());
    assertEquals(List.of(false, true, false), renditions.stream().map(AudioRendition::isDefault).toList());
  }

  @Test
  void audioByPicksTakesThosePositionsInSourceOrder() {
    HlsRequest request = HlsRequest.of(SOURCE, OUT).withPicks(new TrackPicks(java.util.OptionalInt.empty(), List.of(3, 1), List.of()));

    List<AudioRendition> renditions = audioOf(request, new ArrayList<>());

    assertEquals(List.of(1, 3), renditions.stream().map(AudioRendition::streamIndex).toList());
  }

  @Test
  void noLanguageMatchKeepsAllBesideVideoButFailsAnAudioOnlyRequest() {
    List<String> warnings = new ArrayList<>();
    HlsRequest withVideo = HlsRequest.of(SOURCE, OUT).withAudio(AudioSettings.defaults().withLanguages("fra"));

    assertEquals(3, audioOf(withVideo, warnings).size());
    assertEquals(1, warnings.size(), warnings.toString());

    MediaPlanningException e = assertThrows(MediaPlanningException.class, () -> audioOf(withVideo.withVideo(false), new ArrayList<>()));
    assertTrue(e.getMessage().startsWith("No audio track matches languages [fra]"), e.getMessage());
  }

  @Test
  void subtitlesSkipImageTracksAndLabelByLanguage() {
    List<String> warnings = new ArrayList<>();

    List<SubtitleRendition> renditions = new SubtitleSelector(HlsRequest.of(SOURCE, OUT), Optional.of(Duration.ofMinutes(100)), warnings).select(MOVIE);

    assertEquals(1, renditions.size(), "PGS cannot become WebVTT");
    assertEquals(Set.of(4), Set.copyOf(renditions.stream().map(SubtitleRendition::streamIndex).toList()));
  }
}
