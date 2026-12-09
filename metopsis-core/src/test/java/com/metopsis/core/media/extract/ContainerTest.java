package com.metopsis.core.media.extract;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.core.media.MediaPlanningException;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ContainerTest {

  @Test
  void theExtensionPicksTheMuxer() {
    assertEquals(new Container("mks", "matroska"), Container.of("mks"));
    assertEquals("ipod", Container.of("m4a").muxer(), "FFmpeg's own pick for .m4a");
    assertEquals("adts", Container.of("aac").muxer());
    assertEquals("mka", Container.extensionOf(Path.of("out", "Movie.IT.MKA")));
  }

  @Test
  void refusesUnknownFormatsAndMissingExtensions() {
    MediaPlanningException e = assertThrows(MediaPlanningException.class, () -> Container.of("avi"));
    assertTrue(e.getMessage().startsWith(".avi is not a format Metopsis extracts to; use one of .264, .aac, .ac3"), e.getMessage());
    assertThrows(MediaPlanningException.class, () -> Container.extensionOf(Path.of("track")));
    assertThrows(MediaPlanningException.class, () -> Container.extensionOf(Path.of("track.")));
    assertThrows(MediaPlanningException.class, () -> Container.extensionOf(Path.of(".mka")));
  }

  @Test
  void matroskaTakesAnyCopy() {
    Container mka = Container.of("mka");
    assertTrue(mka.isMatroska());
    assertDoesNotThrow(() -> mka.requireAudioCopy("truehd", "stream 1"));
    assertDoesNotThrow(() -> Container.of("mkv").requireVideoCopy("prores", "stream 0"));
  }

  @Test
  void aRefusedCopyNamesTheContainersThatFit() {
    MediaPlanningException audio =
        assertThrows(MediaPlanningException.class, () -> Container.of("m4a").requireAudioCopy("dts", "stream 2 (dts eng)"));
    assertEquals(
        "stream 2 (dts eng) cannot be copied into .m4a; it fits .dts, .mov, .mp4, .mka, or set codec: aac to re-encode it",
        audio.getMessage());

    MediaPlanningException video =
        assertThrows(MediaPlanningException.class, () -> Container.of("webm").requireVideoCopy("h264", "stream 0 (h264)"));
    assertEquals("stream 0 (h264) cannot be copied into .webm; it fits .264, .h264, .m4v, .mov, .mp4, .ts, .mkv", video.getMessage());
  }

  @Test
  void formatTraits() {
    assertEquals(Optional.of("webvtt"), Container.of("vtt").textEncoder());
    assertEquals(Optional.of("ass"), Container.of("ssa").textEncoder());
    assertEquals(Optional.empty(), Container.of("sup").textEncoder());
    assertTrue(Container.of("m4a").takesAac());
    assertFalse(Container.of("ac3").takesAac());
    assertTrue(Container.of("mov").isAppleMp4());
    assertFalse(Container.of("m4v").isAppleMp4(), ".m4v is muxed as ipod");
  }
}
