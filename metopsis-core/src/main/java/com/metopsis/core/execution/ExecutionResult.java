package com.metopsis.core.execution;

import com.metopsis.core.command.LogLevel;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The outcome of a process run. Exhaustive by construction, so callers can {@code switch} over it
 * without a default branch:
 *
 * <pre>{@code
 * switch (result) {
 *   case Succeeded s -> publish(s);
 *   case Failed f -> log.error("ffmpeg exited {}: {}", f.exitCode(), f.errorSummary());
 *   case Cancelled c -> cleanup();
 *   case TimedOut t -> retryLater();
 * }
 * }</pre>
 */
public sealed interface ExecutionResult {

  /** The full command line, executable first. */
  List<String> commandLine();

  /** Wall-clock time from start to exit. */
  Duration elapsed();

  /** The last log lines (bounded by {@link ExecutionOptions#logTailSize()}). */
  List<LogLine> logTail();

  /** The last progress report received, if any. */
  Optional<Progress> lastProgress();

  default boolean isSuccess() {
    return this instanceof Succeeded;
  }

  /**
   * Returns this result if it is a success, otherwise throws {@link FFmpegExecutionException}
   * carrying the result.
   */
  default Succeeded orThrow() {
    if (this instanceof Succeeded s) {
      return s;
    }
    throw new FFmpegExecutionException(this);
  }

  /** Exit code 0, no fatal error logged, no stop requested. */
  record Succeeded(
      List<String> commandLine, Duration elapsed, List<LogLine> logTail, Optional<Progress> lastProgress)
      implements ExecutionResult {
    public Succeeded {
      commandLine = List.copyOf(commandLine);
      logTail = List.copyOf(logTail);
      Objects.requireNonNull(elapsed);
      Objects.requireNonNull(lastProgress);
    }
  }

  /**
   * Non-zero exit code without a stop request, or exit code 0 after FFmpeg logged a fatal error:
   * FFmpeg ends some refusals (e.g. {@code -n} with an existing output) with status 0, so the exit
   * code alone cannot be trusted.
   */
  record Failed(
      int exitCode,
      List<String> commandLine,
      Duration elapsed,
      List<LogLine> logTail,
      Optional<Progress> lastProgress)
      implements ExecutionResult {
    public Failed {
      commandLine = List.copyOf(commandLine);
      logTail = List.copyOf(logTail);
      Objects.requireNonNull(elapsed);
      Objects.requireNonNull(lastProgress);
    }

    /**
     * The error-level lines of the log tail, or the last few lines if FFmpeg logged no explicit
     * error (it sometimes exits non-zero after only a warning).
     */
    public String errorSummary() {
      List<LogLine> errors =
          logTail.stream().filter(l -> l.level().isAtLeastAsSevereAs(LogLevel.ERROR)).toList();
      List<LogLine> relevant =
          errors.isEmpty() ? logTail.subList(Math.max(0, logTail.size() - 5), logTail.size()) : errors;
      return relevant.stream().map(LogLine::message).collect(Collectors.joining(" | "));
    }
  }

  /** Stopped on request. Outputs may be partial but are normally finalized (FFmpeg handled {@code q}). */
  record Cancelled(
      List<String> commandLine, Duration elapsed, List<LogLine> logTail, Optional<Progress> lastProgress)
      implements ExecutionResult {
    public Cancelled {
      commandLine = List.copyOf(commandLine);
      logTail = List.copyOf(logTail);
      Objects.requireNonNull(elapsed);
      Objects.requireNonNull(lastProgress);
    }
  }

  /** Stopped because {@link ExecutionOptions#timeout()} elapsed. */
  record TimedOut(
      Duration timeout,
      List<String> commandLine,
      Duration elapsed,
      List<LogLine> logTail,
      Optional<Progress> lastProgress)
      implements ExecutionResult {
    public TimedOut {
      commandLine = List.copyOf(commandLine);
      logTail = List.copyOf(logTail);
      Objects.requireNonNull(timeout);
      Objects.requireNonNull(elapsed);
      Objects.requireNonNull(lastProgress);
    }
  }
}
