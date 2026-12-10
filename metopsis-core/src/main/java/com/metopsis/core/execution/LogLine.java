package com.metopsis.core.execution;

import com.metopsis.core.command.LogLevel;
import java.util.Objects;
import java.util.Optional;

/**
 * One line of FFmpeg's stderr log.
 *
 * @param level the level FFmpeg reported for this line
 * @param context the component that logged it, e.g. {@code libx264 @ 0x55f1...}, if any
 * @param message the message text
 */
public record LogLine(LogLevel level, Optional<String> context, String message) {

  public LogLine {
    Objects.requireNonNull(level, "level");
    Objects.requireNonNull(context, "context");
    Objects.requireNonNull(message, "message");
  }

  @Override
  public String toString() {
    return "[" + level.ffmpegName() + "] " + context.map(c -> "[" + c + "] ").orElse("") + message;
  }
}
