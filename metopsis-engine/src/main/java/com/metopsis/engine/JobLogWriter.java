package com.metopsis.engine;

import com.metopsis.engine.store.JobLogStore;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Persists job log lines without ever blocking the caller.
 *
 * <p>Callers are FFmpeg's stderr drain threads: a slow database must not stall them (FFmpeg would
 * block on a full pipe). Lines go into a bounded queue; when it is full the line is dropped and
 * counted, with one warning per job. One virtual thread writes batches. {@link #close} flushes what
 * is queued, up to a deadline.
 */
final class JobLogWriter implements AutoCloseable {

  static final int DEFAULT_CAPACITY = 10_000;
  private static final int BATCH = 500;
  private static final long LINGER_MS = 200;
  private static final Logger LOG = LoggerFactory.getLogger(JobLogWriter.class);

  private record Entry(JobId job, JobLogLine line) {}

  private final JobLogStore store;
  private final JobLogFilter filter;
  private final BlockingQueue<Entry> queue;
  private final AtomicLong dropped = new AtomicLong();
  private final Set<JobId> warned = ConcurrentHashMap.newKeySet();
  private final AtomicBoolean closing = new AtomicBoolean();
  private final Thread thread;

  JobLogWriter(JobLogStore store, JobLogFilter filter, int capacity) {
    this.store = store;
    this.filter = filter;
    this.queue = new ArrayBlockingQueue<>(capacity);
    this.thread = Thread.ofVirtual().name("metopsis-job-log-writer").start(this::run);
  }

  /** Queues a line if the filter accepts it; drops it (and counts) when the queue is full. */
  void offer(JobId job, JobLogLine line) {
    if (!filter.accepts(line.logger(), line.level())) {
      return;
    }
    JobLogLine clean = line;
    if (line.message().indexOf('\0') >= 0) {
      // PostgreSQL text cannot hold NUL
      clean = new JobLogLine(line.sequence(), line.at(), line.attempt(), line.level(), line.logger(), line.message().replace("\0", ""));
    }
    if (closing.get() || !queue.offer(new Entry(job, clean))) {
      drop(job);
    }
  }

  long dropped() {
    return dropped.get();
  }

  private void drop(JobId job) {
    dropped.incrementAndGet();
    if (warned.size() > 10_000) {
      warned.clear();
    }
    if (warned.add(job)) {
      LOG.warn("Job log lines of {} are being dropped: the log store cannot keep up (or is closing)", job);
    }
  }

  private void run() {
    try {
      while (!(closing.get() && queue.isEmpty())) {
        Entry first = queue.poll(LINGER_MS, TimeUnit.MILLISECONDS);
        if (first == null) {
          continue;
        }
        List<Entry> batch = new ArrayList<>();
        batch.add(first);
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(LINGER_MS);
        while (batch.size() < BATCH) {
          long left = deadline - System.nanoTime();
          Entry next = left > 0 ? queue.poll(left, TimeUnit.NANOSECONDS) : queue.poll();
          if (next == null) {
            break;
          }
          batch.add(next);
        }
        write(batch);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private void write(List<Entry> batch) {
    Map<JobId, List<JobLogLine>> byJob = new LinkedHashMap<>();
    batch.forEach(e -> byJob.computeIfAbsent(e.job(), k -> new ArrayList<>()).add(e.line()));
    byJob.forEach((job, lines) -> {
      try {
        store.append(job, lines);
      } catch (RuntimeException e) {
        LOG.warn("Could not persist {} log line(s) of job {}", lines.size(), job, e);
        dropped.addAndGet(lines.size());
      }
    });
  }

  /** Flushes queued lines for up to {@code deadline}, then gives up on the rest. */
  void close(Duration deadline) {
    closing.set(true);
    try {
      thread.join(deadline);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    if (thread.isAlive()) {
      thread.interrupt();
      int lost = queue.size();
      dropped.addAndGet(lost);
      LOG.warn("Job log writer did not flush in {}; {} line(s) lost", deadline, lost);
    }
  }

  @Override
  public void close() {
    close(Duration.ofSeconds(10));
  }
}
