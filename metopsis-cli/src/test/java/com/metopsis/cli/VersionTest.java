package com.metopsis.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class VersionTest {

  @Test
  void fallsBackToDevWithoutAJarManifest() {
    // Tests run from target/classes, which has no manifest; the shaded jar sets Implementation-Version.
    String[] lines = new MetopsisCommand.Version().getVersion();
    assertEquals("metopsis dev", lines[0]);
    assertTrue(lines[1].startsWith("Java " + Runtime.version()), lines[1]);
  }
}
