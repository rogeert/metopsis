package com.metopsis.server.api.view;

import java.time.Instant;
import java.util.Objects;

/**
 * A line of a job's log tail.
 *
 * @param sequence increasing per job; pass the last one seen as {@code after} to get newer lines
 * @param level FFmpeg's level name ({@code error}, {@code warning}, {@code info}, …)
 * @param logger the dotted source of the line, e.g. {@code com.metopsis.ffmpeg} for FFmpeg's own output
 */
public record LogLineView(long sequence, Instant at, int attempt, String level, String logger, String message) {

  public LogLineView {
    Objects.requireNonNull(at, "at");
    Objects.requireNonNull(level, "level");
    Objects.requireNonNull(logger, "logger");
    Objects.requireNonNull(message, "message");
  }
}
