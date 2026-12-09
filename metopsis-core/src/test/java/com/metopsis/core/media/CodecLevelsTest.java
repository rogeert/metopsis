package com.metopsis.core.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.metopsis.core.media.internal.Languages;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class CodecLevelsTest {

  @Test
  void h264LevelsFollowTableA1() {
    assertEquals(new CodecLevel("3.0", "avc1.64001E"), VideoCodec.H264.level(640, 360, 30, 900));
    assertEquals(new CodecLevel("3.1", "avc1.64001F"), VideoCodec.H264.level(1280, 720, 30, 3100));
    assertEquals(new CodecLevel("3.2", "avc1.640020"), VideoCodec.H264.level(1280, 720, 60, 3100));
    assertEquals(new CodecLevel("4.0", "avc1.640028"), VideoCodec.H264.level(1920, 1080, 30, 5500));
    // 1080p at a peak above level 4.0's 25 Mbps (High) needs 4.1
    assertEquals("4.1", VideoCodec.H264.level(1920, 1080, 30, 30_000).name());
    assertEquals("4.2", VideoCodec.H264.level(1920, 1080, 60, 8000).name());
    assertEquals("5.1", VideoCodec.H264.level(3840, 2160, 30, 20_000).name());
  }

  @Test
  void hevcAndAv1() {
    assertEquals("hvc1.1.6.L120.B0", VideoCodec.HEVC.level(1920, 1080, 30, 3300).codecs());
    assertEquals("hvc1.1.6.L150.B0", VideoCodec.HEVC.level(3840, 2160, 30, 10_000).codecs());
    assertEquals("av01.0.05M.08", VideoCodec.AV1.level(1280, 720, 30, 1500).codecs());
    assertEquals("av01.0.12M.08", VideoCodec.AV1.level(3840, 2160, 30, 8000).codecs());
  }

  @Test
  void reportsImpossibleCombinations() {
    assertThrows(MediaPlanningException.class, () -> VideoCodec.H264.level(7680, 4320, 120, 100_000));
  }

  @Test
  void mapsContainerLanguagesToHlsTags() {
    assertEquals(Optional.of("it"), Languages.toRfc5646("ita"));
    assertEquals(Optional.of("de"), Languages.toRfc5646("ger"));
    assertEquals(Optional.of("de"), Languages.toRfc5646("deu"));
    assertEquals(Optional.of("en"), Languages.toRfc5646("en"));
    assertEquals(Optional.empty(), Languages.toRfc5646("und"));
    assertEquals(Optional.of("Italian"), Languages.displayName("ita"));
    assertEquals(Optional.of("Japanese"), Languages.displayName("jpn"));
  }
}
