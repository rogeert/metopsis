package com.metopsis.engine;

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
 * short lock and never block on I/O. Persistence is {@link JobLogWriter}'s job; the tail is what
 * a running job shows before its lines are flushed.
 *
 * <p>Sequences are {@code (claimVersion << 32) + n}, n counting per job on this worker. The claim
 * version (the job's version when this worker started it) grows with every claim, even when a
 * shutdown hands the job back and the same attempt runs again elsewhere, so sequences increase
 * across runs and never collide between workers.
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

  /** Numbers and stores a line; returns it so the caller can persist it. */
  JobLogLine append(JobId job, int attempt, long claimVersion, Instant at, LogLevel level, String logger, String message) {
    Tail tail;
    synchronized (tails) {
      Tail existing = tails.remove(job); // re-inserted last: the most recently written job
      tail = existing == null ? new Tail() : existing;
      tails.put(job, tail);
    }
    return tail.append(attempt, claimVersion, at, level, logger, message, linesPerJob);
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

    synchronized JobLogLine append(int attempt, long claimVersion, Instant at, LogLevel level, String logger, String message, int max) {
      JobLogLine line = new JobLogLine((claimVersion << 32) + next++, at, attempt, level, logger, message);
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
