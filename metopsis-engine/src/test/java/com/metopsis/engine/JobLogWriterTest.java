package com.metopsis.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.core.command.LogLevel;
import com.metopsis.engine.TestTasks.Flaky;
import com.metopsis.engine.store.InMemoryJobStore;
import com.metopsis.engine.store.JobLogStore;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class JobLogWriterTest {

  private static final Instant T = Instant.parse("2026-12-06T10:00:00Z");
  private static final JobLogFilter ALL = new JobLogFilter(LogLevel.TRACE, Map.of());

  /** Keeps lines per job by sequence, like a real store would; optionally blocks appends. */
  static final class MemoryLogStore implements JobLogStore {
    final Map<JobId, Map<Long, JobLogLine>> lines = new ConcurrentHashMap<>();
    final AtomicInteger stored = new AtomicInteger();
    volatile CountDownLatch blockAppends;

    @Override
    public void append(JobId job, List<JobLogLine> batch) {
      CountDownLatch block = blockAppends;
      if (block != null) {
        try {
          block.await();
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          return;
        }
      }
      Map<Long, JobLogLine> forJob = lines.computeIfAbsent(job, k -> new ConcurrentHashMap<>());
      batch.forEach(l -> forJob.put(l.sequence(), l));
      stored.addAndGet(batch.size());
    }

    @Override
    public List<JobLogLine> read(JobId job, long after, int limit) {
      return lines.getOrDefault(job, Map.of()).values().stream()
          .filter(l -> l.sequence() > after)
          .sorted(java.util.Comparator.comparingLong(JobLogLine::sequence))
          .limit(limit)
          .toList();
    }
  }

  private static JobLogLine line(long sequence, LogLevel level, String logger, String message) {
    return new JobLogLine(sequence, T, 1, level, logger, message);
  }

  @Test
  void aFullQueueDropsAndCountsWithoutBlockingTheCaller() {
    MemoryLogStore store = new MemoryLogStore();
    store.blockAppends = new CountDownLatch(1);
    JobLogWriter writer = new JobLogWriter(store, ALL, 2);
    JobId job = JobId.random();
    assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
      for (int i = 1; i <= 100; i++) {
        writer.offer(job, line(i, LogLevel.INFO, "x", "line " + i));
      }
    });
    assertTrue(writer.dropped() > 0, "the store is stuck, so lines must have been dropped");
    store.blockAppends.countDown();
    writer.close(Duration.ofSeconds(5));
    assertEquals(100, store.stored.get() + writer.dropped(), "every line is either stored or counted as dropped");
  }

  @Test
  void appliesTheFilterAndStripsNulBeforeStoring() {
    MemoryLogStore store = new MemoryLogStore();
    JobLogWriter writer = new JobLogWriter(store, JobLogFilter.parse("warn", Map.of("com.metopsis.ffmpeg", "info")), 100);
    JobId job = JobId.random();
    writer.offer(job, line(1, LogLevel.INFO, "other", "dropped by root"));
    writer.offer(job, line(2, LogLevel.INFO, "com.metopsis.ffmpeg", "kept\0here"));
    writer.offer(job, line(3, LogLevel.ERROR, "other", "kept too"));
    writer.close(Duration.ofSeconds(5));
    assertEquals(List.of("kept" + "here", "kept too"), store.read(job, 0, 10).stream().map(JobLogLine::message).toList());
    assertEquals(0, writer.dropped(), "filtered lines are not drops");
  }

  @Test
  void closeFlushesWhatIsQueued() {
    MemoryLogStore store = new MemoryLogStore();
    JobLogWriter writer = new JobLogWriter(store, ALL, 1_000);
    JobId job = JobId.random();
    for (int i = 1; i <= 300; i++) {
      writer.offer(job, line(i, LogLevel.INFO, "x", "m" + i));
    }
    writer.close(Duration.ofSeconds(5));
    assertEquals(300, store.read(job, 0, 1_000).size());
  }

  @Test
  void theEnginePersistsFilteredLinesAndMergesThemWithItsTail() throws Exception {
    MemoryLogStore store = new MemoryLogStore();
    TestTasks t = new TestTasks();
    JobHistory history = JobHistory.none().withLogs(store, JobLogFilter.parse("warn", Map.of()));
    EngineConfig config =
        EngineConfig.defaults().withWorkerId("w1").withPollInterval(Duration.ofMillis(50)).withLeaseDuration(Duration.ofMillis(600));
    Job job;
    try (JobEngine engine = JobEngine.start(config, new InMemoryJobStore(), t.registry(), history)) {
      job =
          engine.submit(
              JobSpec.of("x", new Flaky("x", 1))
                  .withRetry(RetryPolicy.attempts(2).withBackoff(Duration.ofMillis(10), Duration.ofMillis(10))));
      engine.whenTerminal(job.id()).get(15, TimeUnit.SECONDS);
      // the tail has everything, even before the writer flushed
      assertEquals(7, engine.log(job.id(), 0).size());
    }
    // closing flushed the writer: only warnings and errors were persisted
    assertEquals(
        List.of("boom #1", "attempt 1 failed: IllegalStateException: boom #1"),
        store.read(job.id(), 0, 100).stream().map(JobLogLine::message).toList());
  }

  @Test
  void aLogOfAnotherWorkersJobIsReadFromTheStore() throws Exception {
    MemoryLogStore store = new MemoryLogStore();
    JobId remote = JobId.random();
    store.append(remote, List.of(line((1L << 32) + 1, LogLevel.WARNING, "com.metopsis.ffmpeg", "from worker a")));
    JobHistory history = JobHistory.none().withLogs(store, ALL);
    try (JobEngine engine = JobEngine.start(EngineConfig.defaults().withWorkerId("b"), new InMemoryJobStore(), new TestTasks().registry(), history)) {
      assertEquals(List.of("from worker a"), engine.log(remote, 0).stream().map(JobLogLine::message).toList());
      assertEquals(List.of(), engine.log(remote, (1L << 32) + 1));
    }
  }

  @Test
  void aFullPersistedPageHidesTailLinesBeyondItSoPollersNeverSkip() throws Exception {
    MemoryLogStore store = new MemoryLogStore();
    TestTasks t = new TestTasks();
    JobHistory history = JobHistory.none().withLogs(store, JobLogFilter.parse("error", Map.of()));
    EngineConfig config = EngineConfig.defaults().withWorkerId("w1").withPollInterval(Duration.ofMillis(50));
    try (JobEngine engine = JobEngine.start(config, new InMemoryJobStore(), t.registry(), history)) {
      Job job = engine.submit(JobSpec.of("x", new Flaky("x", 0)));
      engine.whenTerminal(job.id()).get(15, TimeUnit.SECONDS);
      assertEquals(3, engine.log(job.id(), 0).size(), "tail: started, execution, succeeded");
      // the store already holds a full page of older lines (as if from an earlier run)
      store.append(job.id(), java.util.stream.LongStream.rangeClosed(1, 5_000).mapToObj(i -> line(i, LogLevel.ERROR, "x", "old " + i)).toList());
      List<JobLogLine> page = engine.log(job.id(), 0);
      assertEquals(5_000, page.size());
      assertEquals(5_000L, page.getLast().sequence());
      // the next page starts after it and then includes the tail
      assertEquals(3, engine.log(job.id(), 5_000L).size());
    }
  }
}
