package com.metopsis.jobs;

import com.metopsis.core.command.LogLevel;
import java.time.Instant;
import java.util.Objects;

/**
 * One line a job's task logged (for FFmpeg tasks: the command, then FFmpeg's own log).
 *
 * @param sequence increasing per job, across attempts; clients pass the last one they saw to
 *     {@link JobEngine#log(JobId, long)} to get only newer lines
 * @param attempt the attempt that produced the line
 */
public record JobLogLine(long sequence, Instant at, int attempt, LogLevel level, String message) {

  public JobLogLine {
    Objects.requireNonNull(at, "at");
    Objects.requireNonNull(level, "level");
    Objects.requireNonNull(message, "message");
  }
}
