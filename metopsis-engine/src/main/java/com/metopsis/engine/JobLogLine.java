package com.metopsis.engine;

import com.metopsis.core.command.LogLevel;
import java.time.Instant;
import java.util.Objects;

/**
 * One line a job's task logged (for FFmpeg tasks: the command, then FFmpeg's own log).
 *
 * @param sequence increasing per job across attempts and unique across workers: {@code (claimVersion
 *     << 32) + n}, the claim version being the job's version when the worker started it (it grows
 *     with every claim, also after a shutdown hand-back that re-runs the same attempt). Clients pass the last one they saw to {@link JobEngine#log(JobId, long)} to get
 *     only newer lines
 * @param attempt the attempt that produced the line
 * @param logger a dotted, logback-style source name, e.g. {@code com.metopsis.ffmpeg}; persistence
 *     is filtered by it
 */
public record JobLogLine(long sequence, Instant at, int attempt, LogLevel level, String logger, String message) {

  public JobLogLine {
    Objects.requireNonNull(at, "at");
    Objects.requireNonNull(level, "level");
    Objects.requireNonNull(logger, "logger");
    Objects.requireNonNull(message, "message");
  }
}
