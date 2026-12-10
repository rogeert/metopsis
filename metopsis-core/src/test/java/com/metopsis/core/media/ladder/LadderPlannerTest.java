package com.metopsis.core.media.ladder;

import static com.metopsis.core.media.TestStreams.video;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.metopsis.core.media.MediaPlanningException;
import com.metopsis.core.media.VideoCodec;
import java.util.List;
import org.junit.jupiter.api.Test;

class LadderPlannerTest {

  private static List<String> names(List<VideoRendition> renditions) {
    return renditions.stream().map(VideoRendition::name).toList();
  }

  private static List<String> sizes(List<VideoRendition> renditions) {
    return renditions.stream().map(r -> r.width() + "x" + r.height()).toList();
  }

  @Test
  void fullHdSourceUsesTheWholeStandardLadder() {
    List<VideoRendition> r = LadderPlanner.plan(Ladder.standard(), video(1920, 1080, "25/1"), VideoCodec.H264);
    assertEquals(List.of("1920x1080", "1280x720", "852x480", "640x360"), sizes(r));
    VideoRendition top = r.getFirst();
    assertEquals("1080p", top.name());
    assertEquals(5000, top.bitrateKbps());
    assertEquals(5500, top.maxRateKbps());
    assertEquals(8250, top.bufferSizeKbps());
    assertEquals("avc1.640028", top.level().codecs());
  }

  @Test
  void neverUpscalesAndKeepsTheSmallerBoxBudgetForTheNativeSize() {
    List<VideoRendition> r = LadderPlanner.plan(Ladder.standard(), video(1280, 720, "30/1"), VideoCodec.H264);
    assertEquals(List.of("1280x720", "852x480", "640x360"), sizes(r));
    assertEquals(2800, r.getFirst().bitrateKbps());
  }

  @Test
  void renditionsAreNamedAfterTheQualityTheyFill() {
    // 2.39:1 scope: each rendition fills its box's width, so it keeps the rung's name
    List<VideoRendition> r = LadderPlanner.plan(Ladder.standard(), video(1920, 804, "24/1"), VideoCodec.H264);
    assertEquals(List.of("1920x804", "1280x536", "854x356", "640x268"), sizes(r));
    assertEquals(List.of("1080p", "720p", "480p", "360p"), r.stream().map(VideoRendition::name).toList());
  }

  @Test
  void inBetweenSourceGetsANativeTopRung() {
    List<VideoRendition> r = LadderPlanner.plan(Ladder.standard(), video(1600, 900, "24/1"), VideoCodec.H264);
    assertEquals(List.of("1600x900", "1280x720", "852x480", "640x360"), sizes(r));
    assertEquals("900p", r.getFirst().name());
    // 1080p budget scaled to the area actually used: 5000 * 1.44M / 2.07M
    assertEquals(3472, r.getFirst().bitrateKbps());
  }

  @Test
  void scopeFilmKeepsItsAspectRatioAndSpendsLessBitrate() {
    List<VideoRendition> r = LadderPlanner.plan(Ladder.standard(), video(1920, 804, "24000/1001"), VideoCodec.H264);
    assertEquals(List.of("1920x804", "1280x536", "854x356", "640x268"), sizes(r));
    assertEquals(3722, r.getFirst().bitrateKbps());
  }

  @Test
  void anamorphicSourceIsScaledToSquarePixels() {
    // PAL DVD 16:9: 720x576 with SAR 64:45 displays as 1024x576
    List<VideoRendition> r =
        LadderPlanner.plan(Ladder.standard(), video(720, 576, "25/1", "64:45", null, "progressive"), VideoCodec.H264);
    assertEquals(List.of("1024x576", "852x480", "640x360"), sizes(r));
    assertEquals(List.of("576p", "480p", "360p"), names(r));
  }

  @Test
  void aWideSourceBetweenRungsIsNamedInTheBoxShapeSoNamesFollowQuality() {
    // 1152x480 (2.4:1) fits the 720p box natively: the 648p picture, cropped; not a second "480p"
    List<VideoRendition> wide = LadderPlanner.plan(Ladder.standard(), video(1152, 480, "24/1"), VideoCodec.H264);
    assertEquals("1152x480", sizes(wide).getFirst());
    assertEquals(List.of("648p", "480p", "360p"), names(wide));
    // 1600x668 scope: the 900p picture, above the 720p rendition it is better than
    List<VideoRendition> scope = LadderPlanner.plan(Ladder.standard(), video(1600, 668, "24/1"), VideoCodec.H264);
    assertEquals(List.of("900p", "720p", "480p", "360p"), names(scope));
  }

  @Test
  void customRungNamesBecomeSafeFoldersUniqueIgnoringCase() {
    Ladder ladder =
        Ladder.of(new Rung("HD", 1280, 720, 2800), new Rung("hd", 960, 540, 2000), new Rung("con", 640, 360, 800), new Rung("4/3 SD", 480, 360, 600));
    List<VideoRendition> r = LadderPlanner.plan(ladder, video(1920, 1080, "25/1"), VideoCodec.H264);
    // Windows and macOS would merge HD and hd (named smallest box first); "con" is a Windows device
    assertEquals(List.of("HD-2", "hd", "con_", "4_3_SD"), names(r));
    assertThrows(IllegalArgumentException.class, () -> new Rung(" ", 640, 360, 800));
  }

  @Test
  void tinySourceProducesOneNativeRendition() {
    List<VideoRendition> r = LadderPlanner.plan(Ladder.standard(), video(320, 240, "15/1"), VideoCodec.H264);
    assertEquals(List.of("320x240"), sizes(r));
    assertEquals(400, r.getFirst().bitrateKbps()); // half the 360p budget: the area floor
  }

  @Test
  void codecFactorAndLevelsFollowTheCodec() {
    VideoRendition hevc =
        LadderPlanner.plan(Ladder.uhd(), video(3840, 2160, "60/1"), VideoCodec.HEVC).getFirst();
    assertEquals(9600, hevc.bitrateKbps());
    assertEquals("hvc1.1.6.L153.B0", hevc.level().codecs()); // 2160p60 needs level 5.1

    VideoRendition av1 = LadderPlanner.plan(Ladder.standard(), video(1920, 1080, "30/1"), VideoCodec.AV1).getFirst();
    assertEquals(2500, av1.bitrateKbps());
    assertEquals("av01.0.08M.08", av1.level().codecs());
  }

  @Test
  void rejectsSourcesWithoutFrameRate() {
    assertThrows(MediaPlanningException.class,
        () -> LadderPlanner.plan(Ladder.standard(), video(1920, 1080, "0/0"), VideoCodec.H264));
  }
}
