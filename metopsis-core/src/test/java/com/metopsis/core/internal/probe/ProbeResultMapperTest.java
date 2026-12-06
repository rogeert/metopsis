package com.metopsis.core.internal.probe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.core.probe.AudioStream;
import com.metopsis.core.probe.ProbeResult;
import com.metopsis.core.probe.Rational;
import com.metopsis.core.probe.SubtitleStream;
import com.metopsis.core.probe.VideoStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ProbeResultMapperTest {

  @Test
  void mapsAMatroskaFileWithVideoTwoAudioTracksAndSubtitles() throws IOException {
    ProbeResult result = ProbeResultMapper.map(fixture("/probe/mkv-h264-2aac-srt.json"));

    assertEquals("matroska,webm", result.format().formatName());
    assertEquals(4, result.format().streamCount());
    assertEquals(Optional.of(Duration.ofMillis(2066)), result.format().duration());

    VideoStream video = result.primaryVideo().orElseThrow();
    assertEquals(640, video.width());
    assertEquals(360, video.height());
    assertEquals(Optional.of("yuv420p"), video.pixelFormat());
    assertEquals(25.0, video.frameRate().map(Rational::toDouble).orElseThrow(), 1e-9);
    assertEquals(Optional.of(new Rational(16, 9)), video.displayAspectRatio());
    assertEquals(Optional.of("High"), video.header().profile());
    assertFalse(video.isHdr());
    assertFalse(video.isInterlaced());
    // Matroska keeps stream durations in a DURATION tag
    assertEquals(Optional.of(Duration.ofMillis(2023)), video.header().duration());

    List<AudioStream> audio = result.audioStreams();
    assertEquals(2, audio.size());
    assertEquals(Optional.of("ita"), audio.get(0).header().language());
    assertTrue(audio.get(0).header().isDefault());
    assertEquals(Optional.of("eng"), audio.get(1).header().language());
    assertEquals(44100, audio.get(1).sampleRate().getAsInt());

    SubtitleStream subtitle = result.subtitleStreams().getFirst();
    assertTrue(subtitle.isTextBased());
    assertEquals(Optional.of("ita"), subtitle.header().language());
    assertEquals(List.of(), result.chapters());
  }

  @Test
  void parsesSexagesimalDurations() {
    assertEquals(Optional.of(Duration.parse("PT1H2M3.5S")), ProbeResultMapper.sexagesimal("01:02:03.500000000"));
    assertEquals(Optional.empty(), ProbeResultMapper.sexagesimal("N/A"));
  }

  private static String fixture(String path) throws IOException {
    try (InputStream in = ProbeResultMapperTest.class.getResourceAsStream(path)) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }
}
