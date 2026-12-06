package com.metopsis.core.command;

import java.util.Locale;
import java.util.Optional;

/** FFmpeg log levels, ordered from least to most verbose. */
public enum LogLevel {
  QUIET,
  PANIC,
  FATAL,
  ERROR,
  WARNING,
  INFO,
  VERBOSE,
  DEBUG,
  TRACE;

  /** The name FFmpeg uses on the command line and in {@code [level]} log prefixes. */
  public String ffmpegName() {
    return name().toLowerCase(Locale.ROOT);
  }

  /** Whether this level is at least as severe as {@code other}. */
  public boolean isAtLeastAsSevereAs(LogLevel other) {
    return ordinal() <= other.ordinal();
  }

  public static Optional<LogLevel> fromFfmpegName(String name) {
    for (LogLevel level : values()) {
      if (level.ffmpegName().equals(name)) {
        return Optional.of(level);
      }
    }
    return Optional.empty();
  }
}
