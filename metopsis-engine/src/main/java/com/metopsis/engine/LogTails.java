package com.metopsis.engine;

import com.metopsis.core.command.LogLevel;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The last lines each job logged. Appends come from FFmpeg's pipe-draining threads, so they take
 * only a per-job lock and never block. A tail lives as long as its job is in the {@link JobTable}.
 */
final class LogTails {

  private final int linesPerJob;
  private final Map<JobId, Tail> tails = new ConcurrentHashMap<>();

  LogTails(int linesPerJob) {
    this.linesPerJob = linesPerJob;
  }

  /** Numbers and stores a line; returns it so it can be published. */
  JobLogLine append(JobId job, int attempt, Instant at, LogLevel level, String logger, String message) {
    return tails.computeIfAbsent(job, k -> new Tail()).append(attempt, at, level, logger, message, linesPerJob);
  }

  /** Lines with a sequence greater than {@code after}, oldest first. */
  List<JobLogLine> after(JobId job, long after) {
    Tail tail = tails.get(job);
    return tail == null ? List.of() : tail.after(after);
  }

  void remove(JobId job) {
    tails.remove(job);
  }

  private static final class Tail {
    private final ArrayDeque<JobLogLine> lines = new ArrayDeque<>();
    private long next = 1;

    synchronized JobLogLine append(int attempt, Instant at, LogLevel level, String logger, String message, int max) {
      JobLogLine line = new JobLogLine(next++, at, attempt, level, logger, message);
      lines.addLast(line);
      if (lines.size() > max) {
        lines.removeFirst();
      }
      return line;
    }

    synchronized List<JobLogLine> after(long after) {
      return lines.stream().filter(l -> l.sequence() > after).toList();
    }
  }
}
