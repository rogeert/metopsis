package com.metopsis.api;

import java.time.Instant;
import java.util.Objects;

/**
 * A line of a job's log tail.
 *
 * @param sequence increasing per job; pass the last one seen as {@code after} to get newer lines
 * @param level FFmpeg's level name ({@code error}, {@code warning}, {@code info}, …)
 */
public record LogLineView(long sequence, Instant at, int attempt, String level, String message) {

  public LogLineView {
    Objects.requireNonNull(at, "at");
    Objects.requireNonNull(level, "level");
    Objects.requireNonNull(message, "message");
  }
}
