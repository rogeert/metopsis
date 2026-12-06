package com.metopsis.jobs;

import com.metopsis.core.command.LogLevel;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Bounded, in-memory log tails of the jobs that ran on this worker.
 *
 * <p>Memory is capped twice: the last {@code linesPerJob} lines per job, and the most recently
 * written {@code jobs} jobs. Appends come from FFmpeg's stderr drain threads, so they only take a
 * short lock and never block on I/O. Logs are local to the worker that ran the attempt; a
 * persistent store can replace this later without changing {@link JobEngine#log(JobId, long)}.
 */
final class JobLogs {

  static final int DEFAULT_LINES_PER_JOB = 500;
  static final int DEFAULT_JOBS = 1_000;

  private final int linesPerJob;
  private final Map<JobId, Tail> tails;

  JobLogs(int linesPerJob, int jobs) {
    if (linesPerJob < 1 || jobs < 1) {
      throw new IllegalArgumentException("linesPerJob and jobs must be positive");
    }
    this.linesPerJob = linesPerJob;
    // insertion order, refreshed on write only: reading a log must not keep an old job alive
    this.tails = new LinkedHashMap<>(16, 0.75f, false) {
      @Override
      protected boolean removeEldestEntry(Map.Entry<JobId, Tail> eldest) {
        return size() > jobs;
      }
    };
  }

  void append(JobId job, int attempt, Instant at, LogLevel level, String message) {
    Tail tail;
    synchronized (tails) {
      Tail existing = tails.remove(job); // re-inserted last: the most recently written job
      tail = existing == null ? new Tail() : existing;
      tails.put(job, tail);
    }
    tail.append(attempt, at, level, message, linesPerJob);
  }

  /** Lines with a sequence greater than {@code after}, oldest first. */
  List<JobLogLine> after(JobId job, long after) {
    Tail tail;
    synchronized (tails) {
      tail = tails.get(job);
    }
    return tail == null ? List.of() : tail.after(after);
  }

  private static final class Tail {
    private final ArrayDeque<JobLogLine> lines = new ArrayDeque<>();
    private long next = 1;

    synchronized void append(int attempt, Instant at, LogLevel level, String message, int max) {
      lines.addLast(new JobLogLine(next++, at, attempt, level, message));
      if (lines.size() > max) {
        lines.removeFirst();
      }
    }

    synchronized List<JobLogLine> after(long after) {
      return lines.stream().filter(l -> l.sequence() > after).toList();
    }
  }
}
