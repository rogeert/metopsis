package com.metopsis.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.core.command.LogLevel;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JobLogFilterTest {

  private static final JobLogFilter FILTER =
      JobLogFilter.parse("info", Map.of("com.metopsis.ffmpeg", "warn", "com.metopsis", "debug", "com.metopsis.engine.dispatch", "off"));

  @Test
  void rootAppliesWhenNoPrefixMatches() {
    assertTrue(FILTER.accepts("org.other", LogLevel.INFO));
    assertTrue(FILTER.accepts("org.other", LogLevel.ERROR));
    assertFalse(FILTER.accepts("org.other", LogLevel.VERBOSE));
  }

  @Test
  void theLongestPrefixWins() {
    assertFalse(FILTER.accepts("com.metopsis.ffmpeg", LogLevel.INFO));
    assertTrue(FILTER.accepts("com.metopsis.ffmpeg", LogLevel.WARNING));
    assertTrue(FILTER.accepts("com.metopsis.ffmpeg.stderr", LogLevel.ERROR));
    assertTrue(FILTER.accepts("com.metopsis.engine.task", LogLevel.DEBUG));
    assertFalse(FILTER.accepts("com.metopsis.engine.task", LogLevel.TRACE));
  }

  @Test
  void prefixesMatchWholeNameSegmentsOnly() {
    // com.metopsis.ffmpegx is not under com.metopsis.ffmpeg: it falls to com.metopsis (debug)
    assertTrue(FILTER.accepts("com.metopsis.ffmpegx", LogLevel.INFO));
    assertTrue(FILTER.accepts("com.metopsis.ffmpegx", LogLevel.DEBUG));
  }

  @Test
  void offDropsEveryLevel() {
    for (LogLevel level : LogLevel.values()) {
      assertFalse(FILTER.accepts("com.metopsis.engine.dispatch", level), level.name());
    }
  }

  @Test
  void warnAndWarningAreTheSameLevel() {
    assertEquals(
        JobLogFilter.parse("warn", Map.of()), JobLogFilter.parse("WARNING", Map.of()));
    assertEquals(LogLevel.WARNING, JobLogFilter.parse("warn", Map.of()).root());
  }

  @Test
  void parsesEveryDocumentedLevelName() {
    assertEquals(LogLevel.TRACE, JobLogFilter.parse("trace", Map.of()).root());
    assertEquals(LogLevel.DEBUG, JobLogFilter.parse("debug", Map.of()).root());
    assertEquals(LogLevel.VERBOSE, JobLogFilter.parse("verbose", Map.of()).root());
    assertEquals(LogLevel.INFO, JobLogFilter.parse("info", Map.of()).root());
    assertEquals(LogLevel.ERROR, JobLogFilter.parse("error", Map.of()).root());
    assertEquals(LogLevel.FATAL, JobLogFilter.parse("fatal", Map.of()).root());
    assertEquals(LogLevel.QUIET, JobLogFilter.parse("off", Map.of()).root());
  }

  @Test
  void rejectsUnknownLevels() {
    assertThrows(IllegalArgumentException.class, () -> JobLogFilter.parse("loud", Map.of()));
    assertThrows(IllegalArgumentException.class, () -> JobLogFilter.parse("info", Map.of("a.b", "loud")));
  }
}
