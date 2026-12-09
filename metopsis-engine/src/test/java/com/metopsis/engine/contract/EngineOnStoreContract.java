package com.metopsis.engine.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.core.command.LogLevel;
import com.metopsis.engine.EngineConfig;
import com.metopsis.engine.Job;
import com.metopsis.engine.JobEngine;
import com.metopsis.engine.JobGraph;
import com.metopsis.engine.JobHistory;
import com.metopsis.engine.JobId;
import com.metopsis.engine.JobLogFilter;
import com.metopsis.engine.JobLogLine;
import com.metopsis.engine.JobSpec;
import com.metopsis.engine.JobStatus;
import com.metopsis.engine.RetryPolicy;
import com.metopsis.engine.store.JobLogStore;
import com.metopsis.engine.store.JobStore;
import com.metopsis.engine.task.TaskHandler;
import com.metopsis.engine.task.TaskPayload;
import com.metopsis.engine.task.TaskRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;

/**
 * What engines must do on any {@link JobStore}: run each job once across workers, recover expired
 * leases, carry a cancel from one worker to the owner, hand work back on shutdown and survive a
 * restart. A persistent store's test extends this, returning store instances over one shared
 * storage (and registering {@link Work} with its payload codec).
 */
public abstract class EngineOnStoreContract {

  /** The payload these tests run: counts its executions, optionally blocks until released. */
  public record Work(String key, boolean block) implements TaskPayload {
    @Override
    public String type() {
      return "contract-work";
    }
  }

  /** {@code n} stores over the same data (the in-memory store returns one instance n times). */
  protected abstract List<JobStore> stores(int n);

  /**
   * The log store the engines persist to, shared by all of them; empty skips the log tests. A
   * persistent store's test overrides it (it must keep a line once per {@code (job, sequence)}).
   */
  protected Optional<JobLogStore> logStore() {
    return Optional.empty();
  }

  private final Map<String, AtomicInteger> executions = new ConcurrentHashMap<>();
  private final Set<String> running = ConcurrentHashMap.newKeySet();
  private final CountDownLatch release = new CountDownLatch(1);

  private TaskRegistry registry() {
    return TaskRegistry.empty()
        .register(
            new TaskHandler<Work>() {
              @Override
              public Class<Work> payloadType() {
                return Work.class;
              }

              @Override
              public void execute(Work work, com.metopsis.engine.task.TaskContext context) throws Exception {
                int run = executions.computeIfAbsent(work.key(), k -> new AtomicInteger()).incrementAndGet();
                context.log("contract.work", LogLevel.INFO, "run " + run);
                running.add(work.key());
                if (work.block()) {
                  release.await();
                }
              }
            });
  }

  private static EngineConfig config(String worker) {
    return EngineConfig.defaults()
        .withWorkerId(worker)
        .withPool("default", 3)
        .withPollInterval(Duration.ofMillis(50))
        .withLeaseDuration(Duration.ofMillis(600))
        .withProgressInterval(Duration.ZERO)
        .withShutdownGrace(Duration.ofMillis(200));
  }

  private static JobSpec work(String key, boolean block) {
    return JobSpec.of(key, new Work(key, block));
  }

  private static void waitFor(BooleanSupplier condition) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
    while (!condition.getAsBoolean()) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError("condition not met in 15 s");
      }
      Thread.sleep(10);
    }
  }

  @Test
  void twoEnginesRunEveryJobExactlyOnce() throws Exception {
    List<JobStore> stores = stores(2);
    try (JobEngine a = JobEngine.start(config("worker-a"), stores.get(0), registry());
        JobEngine b = JobEngine.start(config("worker-b"), stores.get(1), registry())) {
      JobGraph.Builder graph = JobGraph.builder();
      for (int i = 0; i < 20; i++) {
        graph.add("j" + i, work("j" + i, false));
      }
      for (Job job : a.submit(graph.build())) {
        assertEquals(JobStatus.SUCCEEDED, a.whenTerminal(job.id()).get(20, TimeUnit.SECONDS).status());
      }
      assertEquals(20, executions.size());
      executions.values().forEach(n -> assertEquals(1, n.get()));
      assertTrue(b.isRunning());
    }
  }

  @Test
  void aJobOfACrashedWorkerIsRecoveredWhenItsLeaseExpires() throws Exception {
    JobStore store = stores(1).getFirst();
    Instant longAgo = Instant.now().minusSeconds(60);
    Job orphan =
        Job.create(JobId.random(), Optional.empty(), work("orphan", false).withRetry(RetryPolicy.attempts(2).withBackoff(Duration.ZERO, Duration.ZERO)), Set.of(), longAgo)
            .start("crashed", longAgo, longAgo.plusSeconds(30));
    store.insertAll(List.of(orphan));
    try (JobEngine engine = JobEngine.start(config("w1"), store, registry())) {
      Job done = engine.whenTerminal(orphan.id()).get(20, TimeUnit.SECONDS);
      assertEquals(JobStatus.SUCCEEDED, done.status());
      assertEquals(2, done.attempt());
    }
  }

  @Test
  void aCancelByAnotherWorkerReachesTheOwner() throws Exception {
    List<JobStore> stores = stores(2);
    try (JobEngine owner = JobEngine.start(config("encoder"), stores.get(0), registry());
        JobEngine other = JobEngine.start(config("ui-node"), stores.get(1), registry())) {
      Job job = owner.submit(work("long", true));
      waitFor(() -> running.contains("long"));
      assertTrue(other.cancel(job.id()));
      assertEquals(JobStatus.CANCELLED, owner.whenTerminal(job.id()).get(15, TimeUnit.SECONDS).status());
    }
  }

  @Test
  void shutdownHandsRunningJobsBackWithoutConsumingAnAttempt() throws Exception {
    JobStore store = stores(1).getFirst();
    Job job;
    try (JobEngine engine = JobEngine.start(config("w1"), store, registry())) {
      job = engine.submit(work("long", true));
      waitFor(() -> running.contains("long"));
    }
    Job after = store.find(job.id()).orElseThrow();
    assertEquals(JobStatus.QUEUED, after.status());
    assertEquals(0, after.attempt());
    assertTrue(after.worker().isEmpty());
  }

  @Test
  void aNewEngineFinishesWhatAnEarlierOneHandedBack() throws Exception {
    List<JobStore> stores = stores(2);
    Job job;
    try (JobEngine first = JobEngine.start(config("w1"), stores.get(0), registry())) {
      job = first.submit(work("long", true));
      waitFor(() -> running.contains("long"));
    }
    release.countDown();
    try (JobEngine second = JobEngine.start(config("w2"), stores.get(1), registry())) {
      Job done = second.whenTerminal(job.id()).get(20, TimeUnit.SECONDS);
      assertEquals(JobStatus.SUCCEEDED, done.status());
      assertEquals(1, done.attempt(), "the hand-back did not consume an attempt");
      assertEquals(2, executions.get("long").get(), "once per engine, the first one was interrupted");
    }
  }

  @Test
  void aRunHandedBackAndRepeatedElsewhereKeepsBothRunsLogLines() throws Exception {
    JobLogStore logs = logStore().orElse(null);
    org.junit.jupiter.api.Assumptions.assumeTrue(logs != null, "this store's test has no log store");
    List<JobStore> stores = stores(2);
    JobHistory history = JobHistory.none().withLogs(logs, JobLogFilter.parse("trace", Map.of()));
    Job job;
    try (JobEngine first = JobEngine.start(config("w1"), stores.get(0), registry(), history)) {
      job = first.submit(work("long", true));
      waitFor(() -> running.contains("long"));
    }
    release.countDown();
    try (JobEngine second = JobEngine.start(config("w2"), stores.get(1), registry(), history)) {
      second.whenTerminal(job.id()).get(20, TimeUnit.SECONDS);
    }
    // the same attempt (1) ran twice, on two workers each numbering its lines from 1
    List<JobLogLine> lines = logs.read(job.id(), 0, 1_000);
    List<String> messages = lines.stream().map(JobLogLine::message).toList();
    assertTrue(messages.contains("run 1") && messages.contains("run 2"), messages.toString());
    assertTrue(messages.indexOf("run 1") < messages.indexOf("run 2"), "oldest first: " + messages);
    assertEquals(lines.size(), lines.stream().map(JobLogLine::sequence).distinct().count(), "no two lines share a sequence");
    assertTrue(messages.contains("attempt 1 started on w1") && messages.contains("attempt 1 started on w2"), messages.toString());
  }
}
