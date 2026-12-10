package com.metopsis.core.it;

import com.metopsis.core.testing.TestMedia;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.core.Capabilities;
import com.metopsis.core.Version;
import com.metopsis.core.probe.AudioStream;
import com.metopsis.core.probe.ProbeException;
import com.metopsis.core.probe.ProbeResult;
import com.metopsis.core.probe.VideoStream;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ProbeAndBinaryIT {

  @Test
  void readsVersionAndCapabilities() throws Exception {
    Version version = TestMedia.binary().version();
    assertTrue(version.major() >= 4, "unexpected version " + version);

    Capabilities caps = TestMedia.binary().capabilities();
    assertTrue(caps.hasEncoder("libx264"), "libx264 missing");
    assertTrue(caps.hasEncoder("aac"));
    assertTrue(caps.hasFilter("scale"));
    assertTrue(caps.hasFilter("testsrc2"));
    assertFalse(caps.hardwareAccelerations().contains("Hardware acceleration methods:"));
  }

  @Test
  void probesGeneratedSample() throws Exception {
    ProbeResult result = TestMedia.ffprobe().probe(TestMedia.sample());

    VideoStream video = result.primaryVideo().orElseThrow();
    assertEquals(1280, video.width());
    assertEquals(720, video.height());
    assertEquals(Optional.of("h264"), video.header().codecName());
    assertEquals(25.0, video.frameRate().orElseThrow().toDouble(), 1e-9);

    AudioStream audio = result.audioStreams().getFirst();
    assertEquals(48000, audio.sampleRate().getAsInt());
    assertEquals(2, audio.channels().getAsInt());
    assertEquals(Optional.of("ita"), audio.header().language());

    Duration duration = result.duration().orElseThrow();
    assertTrue(duration.compareTo(Duration.ofMillis(5900)) > 0 && duration.compareTo(Duration.ofMillis(6200)) < 0,
        "duration " + duration);
  }

  @Test
  void reportsUnreadableInputsAsProbeException() throws Exception {
    ProbeException e =
        assertThrows(
            ProbeException.class,
            () -> TestMedia.ffprobe().probe(TestMedia.workDir().resolve("does-not-exist.mkv")));
    assertTrue(e.getMessage().contains("No such file"), e.getMessage());
  }
}
