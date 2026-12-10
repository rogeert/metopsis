package com.metopsis.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class MetopsisServerPropertiesTest {

  @Test
  void eventTimingsThatWouldSpinAreRejected() {
    assertThrows(IllegalArgumentException.class, () -> new MetopsisServerProperties.Events(10, 10, Duration.ZERO, Duration.ofMinutes(30)));
    assertThrows(IllegalArgumentException.class, () -> new MetopsisServerProperties.Events(10, 10, Duration.ofSeconds(15), Duration.ZERO));
    new MetopsisServerProperties.Events(10, 10, Duration.ofSeconds(15), Duration.ofMinutes(30));
  }

  @Test
  void jobsDirectoryIsRelativeToTheWorkingDirectory() {
    MetopsisServerProperties properties = properties(".");
    assertEquals(Path.of("").toAbsolutePath(), properties.jobsPath());
    assertEquals(Path.of("media/jobs").toAbsolutePath(), properties("media/../media/jobs").jobsPath());
  }

  @Test
  void aDefaultLinkLifetimeBeyondTheMaximumIsRejected() {
    assertThrows(
        IllegalArgumentException.class,
        () -> new MetopsisServerProperties.Playback("http://h", null, null, Duration.ofHours(25), Duration.ofHours(24), "v"));
    assertThrows(
        IllegalArgumentException.class, () -> new MetopsisServerProperties.Playback("http://h", null, null, Duration.ZERO, Duration.ofHours(24), "v"));
    assertEquals("http://h", new MetopsisServerProperties.Playback("http://h/", null, null, Duration.ofHours(2), Duration.ofHours(24), "v").baseUrl());
  }

  private static MetopsisServerProperties properties(String jobsDirectory) {
    return new MetopsisServerProperties(
        jobsDirectory,
        new MetopsisServerProperties.Events(10, 10, Duration.ofSeconds(15), Duration.ofMinutes(30)),
        new MetopsisServerProperties.Security("realm_access.roles"),
        new MetopsisServerProperties.Ui(null),
        java.util.List.of(),
        new MetopsisServerProperties.Library(null, "hls", new MetopsisServerProperties.Templates("m", "m", "e", "e")),
        new MetopsisServerProperties.Playback("http://localhost:8088", null, null, Duration.ofHours(2), Duration.ofHours(24), "v"));
  }
}
