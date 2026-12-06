package com.metopsis.server;

import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class MetopsisServerPropertiesTest {

  @Test
  void eventTimingsThatWouldSpinAreRejected() {
    assertThrows(IllegalArgumentException.class, () -> new MetopsisServerProperties.Events(10, 10, Duration.ZERO, Duration.ofMinutes(30)));
    assertThrows(IllegalArgumentException.class, () -> new MetopsisServerProperties.Events(10, 10, Duration.ofSeconds(15), Duration.ZERO));
    new MetopsisServerProperties.Events(10, 10, Duration.ofSeconds(15), Duration.ofMinutes(30));
  }
}
