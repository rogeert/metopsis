package com.metopsis.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.engine.TestTasks.Flaky;
import com.metopsis.engine.TestTasks.Gate;
import com.metopsis.engine.TestTasks.Sleep;
import com.metopsis.engine.store.InMemoryJobStore;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class JobEngineTest {

  private static EngineConfig config(String worker) {
    return EngineConfig.defaults()
        .withWorkerId(worker)
        .withPool("default", 4)
        .withPool("small", 1)
        .withPool("pair", 2)
        .withPollInterval(Duration.ofMillis(50))
        .withLeaseDuration(Duration.ofMillis(600))
        .withProgressInterval(Duration.ZERO)
        .withShutdownGrace(Duration.ofMillis(200));
  }

  private static Job await(JobEngine engine, Job job) throws Exception {
    return engine.whenTerminal(job.id()).get(15, TimeUnit.SECONDS);
  }

  private static JobSpec sleep(String name, long millis) {
    return JobSpec.of(name, new Sleep(name, Duration.ofMillis(millis)));
  }

  @Test
  void dependenciesRunInOrder() throws Exception {
    TestTasks t = new TestTasks();
    try (JobEngine engine = JobEngine.start(config("w1"), new InMemoryJobStore(), t.registry())) {
      List<Job> jobs =
          engine.submit(
              JobGraph.builder("g")
                  .add("c", sleep("c", 30), "b")
                  .add("b", sleep("b", 30), "a")
                  .add("a", sleep("a", 30))
                  .build());
      // the root may already have been claimed: snapshots are taken right after submission
      assertTrue(Set.of(JobStatus.QUEUED, JobStatus.RUNNING, JobStatus.SUCCEEDED).contains(jobs.get(0).status()));
      assertEquals(List.of(JobStatus.WAITING, JobStatus.WAITING), jobs.subList(1, 3).stream().map(Job::status).toList());
      assertEquals(JobStatus.SUCCEEDED, await(engine, jobs.getLast()).status());
      assertEquals(List.of("a", "b", "c"), t.finished);
    }
  }

  @Test
  void aScheduledJobStartsAtItsTimeAndADependentNotBeforeItsOwn() throws Exception {
    TestTasks t = new TestTasks();
    try (JobEngine engine = JobEngine.start(config("w1"), new InMemoryJobStore(), t.registry())) {
      Instant at = Instant.now().plusMillis(600);
      List<Job> jobs =
          engine.submit(
              JobGraph.builder("night")
                  .add("first", sleep("first", 10).withStartAt(at))
                  // its dependency is done long before: it still waits for its own time
                  .add("early", sleep("early", 10))
                  .add("after", sleep("after", 10).withStartAt(at.plusMillis(400)), "early")
                  .build());
      assertEquals(JobStatus.QUEUED, jobs.get(0).status());
      assertEquals(Optional.of(at), jobs.get(0).notBefore(), "claimable from its scheduled start");
      Job first = await(engine, jobs.get(0));
      assertFalse(first.startedAt().orElseThrow().isBefore(at), first.startedAt() + " before " + at);
      Job after = await(engine, jobs.get(2));
      assertFalse(after.startedAt().orElseThrow().isBefore(at.plusMillis(400)));
      // a start already past runs at once
      Job past = await(engine, engine.submit(sleep("past", 10).withStartAt(Instant.now().minusSeconds(60))));
      assertEquals(JobStatus.SUCCEEDED, past.status());
    }
  }

  @Test
  void aBatchCanWaitForAJobOfAnotherOne() throws Exception {
    TestTasks t = new TestTasks();
    try (JobEngine engine = JobEngine.start(config("w1"), new InMemoryJobStore(), t.registry())) {
      Job movie = engine.submit(JobGraph.builder("movie").add("package", sleep("package", 300)).build()).getFirst();
      List<Job> extras =
          engine.submit(JobGraph.builder("extras").addAfter("thumbs", sleep("thumbs", 10), Set.of(movie.id())).add("more", sleep("more", 10), "thumbs").build());
      assertEquals(JobStatus.WAITING, extras.getFirst().status(), "waits for the other batch's job");
      assertEquals(JobStatus.SUCCEEDED, await(engine, extras.getLast()).status());
      assertEquals(List.of("package", "thumbs", "more"), t.finished);

      // the job waited for fails: the waiting batch is skipped, not run
      Job broken = engine.submit(JobGraph.builder("broken").add("x", JobSpec.of("x", new Flaky("x", 9))).build()).getFirst();
      Job skipped = await(engine, engine.submit(JobGraph.builder("later").addAfter("y", sleep("y", 10), Set.of(broken.id())).build()).getFirst());
      assertEquals(JobStatus.SKIPPED, skipped.status());
    }
  }

  @Test
  void poolBoundsConcurrencyWhileOtherPoolsRunInParallel() throws Exception {
    TestTasks t = new TestTasks();
    try (JobEngine engine = JobEngine.start(config("w1"), new InMemoryJobStore(), t.registry())) {
      JobGraph.Builder b = JobGraph.builder();
      for (int i = 0; i < 6; i++) {
        b.add("p" + i, sleep("p" + i, 120).withPool("pair"));
      }
      List<Job> jobs = engine.submit(b.build());
      for (Job j : jobs) {
        assertEquals(JobStatus.SUCCEEDED, await(engine, j).status());
      }
      assertEquals(2, t.maxConcurrent.get());
      assertTrue(engine.pools().stream().allMatch(p -> p.inUse() == 0));
    }
  }

  @Test
  void higherPriorityRunsFirst() throws Exception {
    TestTasks t = new TestTasks();
    try (JobEngine engine = JobEngine.start(config("w1"), new InMemoryJobStore(), t.registry())) {
      Job blocker = engine.submit(JobSpec.of("blocker", new Gate("blocker")).withPool("small"));
      waitFor(() -> t.started.contains("blocker"));
      Job low = engine.submit(sleep("low", 10).withPool("small").withPriority(10));
      Job high = engine.submit(sleep("high", 10).withPool("small").withPriority(90));
      t.release("blocker");
      await(engine, blocker);
      await(engine, low);
      await(engine, high);
      assertEquals(List.of("blocker", "high", "low"), t.started);
    }
  }

  @Test
  void agingLetsOldLowPriorityJobsOvertake() {
    Instant t0 = Instant.parse("2026-12-06T10:00:00Z");
    Job old = Job.create(JobId.random(), Optional.empty(), sleep("old", 1).withPriority(10), Set.of(), t0);
    Job fresh = Job.create(JobId.random(), Optional.empty(), sleep("new", 1).withPriority(50), Set.of(), t0.plusSeconds(3600));
    Instant now = t0.plusSeconds(3600);
    assertTrue(old.effectivePriority(now, Duration.ofMinutes(1)) > fresh.effectivePriority(now, Duration.ofMinutes(1)));
  }

  @Test
  void retriesWithBackoffUntilSuccess() throws Exception {
    TestTasks t = new TestTasks();
    List<String> events = new CopyOnWriteArrayList<>();
    try (JobEngine engine = JobEngine.start(config("w1"), new InMemoryJobStore(), t.registry())) {
      engine.addListener(e -> events.add(e.type()));
      Job job =
          engine.submit(
              JobSpec.of("flaky", new Flaky("f", 2))
                  .withRetry(RetryPolicy.attempts(3).withBackoff(Duration.ofMillis(20), Duration.ofMillis(100))));
      Job done = await(engine, job);
      assertEquals(JobStatus.SUCCEEDED, done.status());
      assertEquals(3, done.attempt());
      waitFor(() -> events.contains("job-succeeded"));
      assertEquals(2, events.stream().filter("job-retrying"::equals).count());
    }
  }

  @Test
  void failureSkipsTheWholeDownstreamGraph() throws Exception {
    TestTasks t = new TestTasks();
    try (JobEngine engine = JobEngine.start(config("w1"), new InMemoryJobStore(), t.registry())) {
      List<Job> jobs =
          engine.submit(
              JobGraph.builder()
                  .add("a", JobSpec.of("a", new Flaky("a", 9)))
                  .add("b", sleep("b", 10), "a")
                  .add("c", sleep("c", 10), "b")
                  .add("independent", sleep("independent", 10))
                  .build());
      Job a = await(engine, jobs.get(0));
      assertEquals(JobStatus.FAILED, a.status());
      assertEquals(Optional.of("IllegalStateException: boom #1"), a.error());
      Job c = await(engine, jobs.stream().filter(j -> j.spec().name().equals("c")).findFirst().orElseThrow());
      assertEquals(JobStatus.SKIPPED, c.status());
      assertEquals(Optional.of("dependency 'b' skipped"), c.error());
      Job independent = await(engine, jobs.stream().filter(j -> j.spec().name().equals("independent")).findFirst().orElseThrow());
      assertEquals(JobStatus.SUCCEEDED, independent.status());
    }
  }

  @Test
  void cancelInterruptsRunningJobsAndSkipsDependents() throws Exception {
    TestTasks t = new TestTasks();
    try (JobEngine engine = JobEngine.start(config("w1"), new InMemoryJobStore(), t.registry())) {
      List<Job> jobs = engine.submit(JobGraph.builder("movie").add("long", sleep("long", 20_000)).add("after", sleep("after", 10), "long").build());
      waitFor(() -> t.started.contains("long"));
      long t0 = System.nanoTime();
      assertTrue(engine.cancel(jobs.get(0).id()));
      Job cancelled = await(engine, jobs.get(0));
      assertEquals(JobStatus.CANCELLED, cancelled.status());
      assertTrue(System.nanoTime() - t0 < TimeUnit.SECONDS.toNanos(2));
      assertEquals(JobStatus.SKIPPED, await(engine, jobs.get(1)).status());
      assertFalse(engine.cancel(jobs.get(0).id()), "already finished");
    }
  }

  @Test
  void timeoutFailsTheAttempt() throws Exception {
    TestTasks t = new TestTasks();
    try (JobEngine engine = JobEngine.start(config("w1"), new InMemoryJobStore(), t.registry())) {
      Job job = engine.submit(sleep("slow", 20_000).withTimeout(Duration.ofMillis(200)));
      Job done = await(engine, job);
      assertEquals(JobStatus.FAILED, done.status());
      assertEquals(Optional.of("timed out after PT0.2S"), done.error());
    }
  }

  @Test
  void shutdownHandsRunningJobsBackWithoutConsumingAnAttempt() throws Exception {
    TestTasks t = new TestTasks();
    InMemoryJobStore store = new InMemoryJobStore();
    Job job;
    try (JobEngine engine = JobEngine.start(config("w1"), store, t.registry())) {
      job = engine.submit(sleep("long", 20_000));
      waitFor(() -> t.started.contains("long"));
    }
    Job after = store.find(job.id()).orElseThrow();
    assertEquals(JobStatus.QUEUED, after.status());
    assertEquals(0, after.attempt());
    assertTrue(after.worker().isEmpty());
  }

  @Test
  void jobsOfACrashedWorkerAreRecoveredWhenTheLeaseExpires() throws Exception {
    TestTasks t = new TestTasks();
    InMemoryJobStore store = new InMemoryJobStore();
    Instant longAgo = Instant.now().minusSeconds(60);
    Job orphan =
        Job.create(JobId.random(), Optional.empty(), sleep("orphan", 10).withRetry(RetryPolicy.attempts(2).withBackoff(Duration.ZERO, Duration.ZERO)), Set.of(), longAgo)
            .start("crashed-worker", longAgo, longAgo.plusSeconds(30));
    store.insertAll(List.of(orphan));
    try (JobEngine engine = JobEngine.start(config("w1"), store, t.registry())) {
      Job done = await(engine, orphan);
      assertEquals(JobStatus.SUCCEEDED, done.status());
      assertEquals(2, done.attempt());
    }
  }

  @Test
  void twoWorkersShareOneStoreAndRunEachJobExactlyOnce() throws Exception {
    TestTasks t = new TestTasks();
    InMemoryJobStore store = new InMemoryJobStore();
    try (JobEngine a = JobEngine.start(config("worker-a"), store, t.registry());
        JobEngine b = JobEngine.start(config("worker-b"), store, t.registry())) {
      JobGraph.Builder graph = JobGraph.builder();
      for (int i = 0; i < 12; i++) {
        graph.add("j" + i, sleep("j" + i, 60).withPool("small"));
      }
      List<String> startedBy = new CopyOnWriteArrayList<>();
      b.addListener(e -> {
        if (e instanceof JobEvent.Started started) {
          startedBy.add(started.job().worker().orElseThrow());
        }
      });
      List<Job> jobs = a.submit(graph.build());
      for (Job j : jobs) {
        Job done = a.whenTerminal(j.id()).get(15, TimeUnit.SECONDS);
        assertEquals(JobStatus.SUCCEEDED, done.status());
      }
      // whichever engine ran it, every job ran exactly once
      t.executions.values().forEach(n -> assertEquals(1, n.get()));
      assertEquals(12, t.executions.size());
      // both "small" pools (one per worker) were used: never more than 2 at once overall
      assertTrue(t.maxConcurrent.get() <= 2);
      // engine b saw every start through the store's change feed, including a's
      waitFor(() -> startedBy.size() == 12);
      assertEquals(Set.of("worker-a", "worker-b"), Set.copyOf(startedBy));
    }
  }

  @Test
  void cancelRequestedOnAnotherWorkerReachesTheOwner() throws Exception {
    TestTasks t = new TestTasks();
    InMemoryJobStore store = new InMemoryJobStore();
    EngineConfig idle = config("ui-node").withPool("small", 1);
    try (JobEngine owner = JobEngine.start(config("encoder"), store, t.registry())) {
      Job job = owner.submit(sleep("long", 20_000));
      waitFor(() -> t.started.contains("long"));
      try (JobEngine other = JobEngine.start(idle, store, t.registry())) {
        assertTrue(other.cancel(job.id()));
        assertTrue(store.find(job.id()).orElseThrow().cancelRequested());
        Job done = owner.whenTerminal(job.id()).get(10, TimeUnit.SECONDS);
        assertEquals(JobStatus.CANCELLED, done.status());
      }
    }
  }

  @Test
  void eventsDescribeTheLifecycleInOrder() throws Exception {
    TestTasks t = new TestTasks();
    List<String> types = new CopyOnWriteArrayList<>();
    try (JobEngine engine = JobEngine.start(config("w1"), new InMemoryJobStore(), t.registry())) {
      engine.addListener(e -> types.add(e.type()));
      Job job = engine.submit(sleep("s", 50));
      await(engine, job);
      waitFor(() -> types.contains("job-succeeded"));
      assertEquals("job-submitted", types.getFirst());
      assertEquals("job-started", types.get(1));
      assertTrue(types.contains("job-progress"));
      assertEquals("job-succeeded", types.getLast());
      Job done = engine.find(job.id()).orElseThrow();
      assertEquals(100.0, done.progress().orElseThrow().percent().getAsDouble(), 1e-9);
    }
  }

  @Test
  void rejectsInvalidSubmissions() {
    TestTasks t = new TestTasks();
    try (JobEngine engine = JobEngine.start(config("w1"), new InMemoryJobStore(), t.registry())) {
      assertThrows(JobRejectedException.class, () -> engine.submit(sleep("x", 1).withPool("gpu")));
      assertThrows(JobRejectedException.class, () -> engine.submit(JobSpec.of("x", new com.metopsis.engine.task.WriteFileTask(java.nio.file.Path.of("/tmp/x"), ""))));
      assertThrows(IllegalArgumentException.class,
          () -> JobGraph.builder().add("a", sleep("a", 1), "b").add("b", sleep("b", 1), "a").build());
      assertThrows(IllegalArgumentException.class, () -> JobGraph.builder().add("a", sleep("a", 1), "missing").build());
    }
  }

  @Test
  void transitionsAreValidated() {
    Job queued = Job.create(JobId.random(), Optional.empty(), sleep("x", 1), Set.of(), Instant.now());
    assertThrows(IllegalJobTransitionException.class, () -> queued.succeed(Instant.now()));
    Job running = queued.start("w", Instant.now(), Instant.now().plusSeconds(1));
    assertEquals(1, running.attempt());
    assertEquals(queued.version() + 1, running.version());
    assertThrows(IllegalJobTransitionException.class, () -> running.queue(Instant.now()));
    assertEquals(Map.of(), running.spec().labels());
  }

  private static void waitFor(java.util.function.BooleanSupplier condition) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    while (!condition.getAsBoolean()) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError("condition not met");
      }
      Thread.sleep(10);
    }
  }

  @Test
  void resubmitCopiesAFinishedJobIntoTheSameGroup() throws Exception {
    TestTasks t = new TestTasks();
    try (JobEngine engine = JobEngine.start(config("w1"), new InMemoryJobStore(), t.registry())) {
      Job failed = await(engine,
          engine.submit(JobGraph.builder("g").add("f", JobSpec.of("f", new Flaky("f", 1)).withRetry(RetryPolicy.none())).build()).getFirst());
      assertEquals(JobStatus.FAILED, failed.status());

      Job copy = engine.resubmit(failed.id());
      assertFalse(copy.id().equals(failed.id()));
      assertEquals(Optional.of("g"), copy.group());
      assertEquals(failed.spec(), copy.spec());
      assertEquals(Set.of(), copy.dependsOn());
      assertEquals(JobStatus.SUCCEEDED, await(engine, copy).status());
      assertEquals(JobStatus.FAILED, engine.find(failed.id()).orElseThrow().status()); // original untouched

      Job gate = engine.submit(JobSpec.of("gate", new Gate("gate")));
      assertThrows(JobNotFinishedException.class, () -> engine.resubmit(gate.id()));
      assertThrows(UnknownJobException.class, () -> engine.resubmit(JobId.random()));
      t.release("gate");
      await(engine, gate);
    }
  }

  @Test
  void isRunningUntilClosed() {
    JobEngine engine = JobEngine.start(config("w1"), new InMemoryJobStore(), new TestTasks().registry());
    try {
      assertTrue(engine.isRunning());
    } finally {
      engine.close();
    }
    assertFalse(engine.isRunning());
  }

  @Test
  void logTailKeepsLinesOfEveryAttemptInOrder() throws Exception {
    TestTasks t = new TestTasks();
    try (JobEngine engine = JobEngine.start(config("w1"), new InMemoryJobStore(), t.registry())) {
      Job job = engine.submit(
          JobSpec.of("x", new Flaky("x", 1)).withRetry(RetryPolicy.attempts(2).withBackoff(Duration.ofMillis(10), Duration.ofMillis(10))));
      assertEquals(JobStatus.SUCCEEDED, await(engine, job).status());

      List<JobLogLine> log = engine.log(job.id(), 0);
      assertEquals(
          List.of(
              "attempt 1 started on w1",
              "x execution 1",
              "boom #1",
              "attempt 1 failed: IllegalStateException: boom #1",
              "attempt 2 started on w1",
              "x execution 2",
              "succeeded"),
          log.stream().map(JobLogLine::message).toList());
      assertEquals(List.of(1, 1, 1, 1, 2, 2, 2), log.stream().map(JobLogLine::attempt).toList());
      // (claim version << 32) + n: n counts 1..7 across attempts, the version grows per claim
      assertEquals(List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L), log.stream().map(l -> l.sequence() & 0xffffffffL).toList());
      List<Long> claims = log.stream().map(l -> l.sequence() >>> 32).toList();
      assertEquals(1, claims.subList(0, 4).stream().distinct().count());
      assertEquals(1, claims.subList(4, 7).stream().distinct().count());
      assertTrue(claims.get(4) > claims.get(0), "the second claim has a higher version");
      assertEquals(log.stream().map(JobLogLine::sequence).sorted().toList(), log.stream().map(JobLogLine::sequence).toList());
      assertEquals(
          List.of("com.metopsis.engine", "com.metopsis.engine.task.flaky", "com.metopsis.engine.task.flaky", "com.metopsis.engine"),
          log.subList(0, 4).stream().map(JobLogLine::logger).toList());
      assertEquals(List.of("x execution 2", "succeeded"), engine.log(job.id(), log.get(4).sequence()).stream().map(JobLogLine::message).toList());
      assertEquals(List.of(), engine.log(JobId.random(), 0));
    }
  }

  // ---- history, wake-ups ---------------------------------------------------------------------

  private static Job finished(String name, Instant at, Set<JobId> deps) {
    return Job.create(JobId.random(), Optional.empty(), sleep(name, 10), deps, at)
        .start("w", at, at.plusSeconds(30))
        .succeed(at);
  }

  @Test
  void purgesFinishedJobsOlderThanTheRetentionButKeepsOnesAnUnfinishedJobNeeds() throws Exception {
    TestTasks t = new TestTasks();
    InMemoryJobStore store = new InMemoryJobStore();
    Instant old = Instant.now().minus(Duration.ofDays(40));
    Job expired = finished("expired", old, Set.of());
    Job needed = finished("needed", old, Set.of());
    Job waiting = Job.create(JobId.random(), Optional.empty(), sleep("waiting", 10).withStartAt(Instant.now().plus(Duration.ofDays(1))), Set.of(needed.id()), Instant.now());
    store.insertAll(List.of(expired, needed, waiting));
    JobHistory history = JobHistory.none().withRetention(Duration.ofDays(30), Duration.ofMillis(50));
    try (JobEngine engine = JobEngine.start(config("w1"), store, t.registry(), history)) {
      waitFor(() -> engine.find(expired.id()).isEmpty());
      assertTrue(store.find(needed.id()).isPresent(), "an unfinished job still depends on it");
      assertEquals(JobStatus.WAITING, store.find(waiting.id()).orElseThrow().status());
    }
  }

  @Test
  void aWaitingJobWhoseDependencyIsGoneIsSkippedNotLeftWaiting() throws Exception {
    TestTasks t = new TestTasks();
    JobId vanished = JobId.random();
    try (JobEngine engine = JobEngine.start(config("w1"), new InMemoryJobStore(), t.registry())) {
      Job job = engine.submit(JobGraph.builder("g").addAfter("y", sleep("y", 10), Set.of(vanished)).build()).getFirst();
      Job skipped = engine.find(job.id()).orElseThrow();
      assertEquals(JobStatus.SKIPPED, skipped.status());
      assertEquals(Optional.of("dependency " + vanished + " no longer exists"), skipped.error());
      assertEquals(List.of(), t.started);
    }
  }

  @Test
  void aQueuedJobOfAnotherWorkerWakesTheDispatcherWithoutWaitingForThePoll() throws Exception {
    TestTasks t = new TestTasks();
    InMemoryJobStore store = new InMemoryJobStore();
    EngineConfig slowPoll = config("worker-b").withPollInterval(Duration.ofSeconds(10));
    try (JobEngine b = JobEngine.start(slowPoll, store, t.registry())) {
      // b's dispatcher is in its 10 s wait; a job written straight to the store (as another
      // worker would) must wake it through the change feed
      Thread.sleep(200); // lets b reach its wait; if it has not, the test is merely less sharp
      Job job = Job.create(JobId.random(), Optional.empty(), sleep("remote", 10).withPool("small"), Set.of(), Instant.now());
      store.insertAll(List.of(job));
      Job done = b.whenTerminal(job.id()).get(5, TimeUnit.SECONDS);
      assertEquals(JobStatus.SUCCEEDED, done.status());
    }
  }

  @Test
  void aCancelRequestWrittenByAnotherWorkerStopsTheJobAtOnce() throws Exception {
    TestTasks t = new TestTasks();
    InMemoryJobStore store = new InMemoryJobStore();
    // a heartbeat every 10 s: only the change feed can make this quick
    EngineConfig owner = config("encoder").withLeaseDuration(Duration.ofSeconds(30));
    try (JobEngine engine = JobEngine.start(owner, store, t.registry())) {
      Job job = engine.submit(JobSpec.of("g", new Gate("g")));
      waitFor(() -> t.started.contains("g"));
      Job running = store.find(job.id()).orElseThrow();
      assertTrue(store.compareAndSet(running, running.requestCancel(Instant.now())));
      Job done = engine.whenTerminal(job.id()).get(5, TimeUnit.SECONDS);
      assertEquals(JobStatus.CANCELLED, done.status());
    }
  }

  @Test
  void whenTerminalNeverMissesAJobThatFinishesWhileItRegisters() throws Exception {
    TestTasks t = new TestTasks();
    try (JobEngine engine = JobEngine.start(config("w1"), new InMemoryJobStore(), t.registry())) {
      for (int round = 0; round < 300; round++) {
        Job job = engine.submit(JobGraph.single(JobSpec.of("f" + round, new Flaky("f" + round, 0)))).getFirst();
        // registers while the job runs and finishes: the race the waiter list used to lose
        assertEquals(JobStatus.SUCCEEDED, engine.whenTerminal(job.id()).get(5, TimeUnit.SECONDS).status());
      }
    }
  }

  @Test
  void whenTerminalDoesNotDependOnTheStoreShowingTheNewValueYet() throws Exception {
    // a store that publishes a change before its own reads show it (the in-memory one does, under
    // its per-key lock): the waiter must still complete
    TestTasks t = new TestTasks();
    InMemoryJobStore inner = new InMemoryJobStore();
    java.util.Set<JobId> hidden = java.util.concurrent.ConcurrentHashMap.newKeySet();
    com.metopsis.engine.store.JobStore lagging =
        (com.metopsis.engine.store.JobStore) java.lang.reflect.Proxy.newProxyInstance(
            getClass().getClassLoader(),
            new Class<?>[] {com.metopsis.engine.store.JobStore.class},
            (proxy, method, args) -> {
              if (method.getName().equals("find") && hidden.contains(args[0])) {
                Job real = inner.find((JobId) args[0]).orElseThrow();
                // still shows the pre-terminal state, as a store mid-write would
                return Optional.of(real.status().isTerminal() ? hiddenView(real) : real);
              }
              try {
                return method.invoke(inner, args);
              } catch (java.lang.reflect.InvocationTargetException e) {
                throw e.getCause();
              }
            });
    try (JobEngine engine = JobEngine.start(config("w1"), lagging, t.registry())) {
      Job job = engine.submit(JobSpec.of("g", new Gate("g")));
      hidden.add(job.id());
      waitFor(() -> t.started.contains("g"));
      var registeredEarly = engine.whenTerminal(job.id());
      t.release("g");
      assertEquals(JobStatus.SUCCEEDED, registeredEarly.get(10, TimeUnit.SECONDS).status());
      // registering after the event, while find still lags, also completes
      assertEquals(JobStatus.SUCCEEDED, engine.whenTerminal(job.id()).get(5, TimeUnit.SECONDS).status());
    }
  }

  /** The running snapshot of a job that has since finished: what a lagging read returns. */
  private static Job hiddenView(Job finished) {
    return Job.create(finished.id(), finished.group(), finished.spec(), finished.dependsOn(), finished.createdAt())
        .start("w1", finished.createdAt(), finished.createdAt().plusSeconds(30));
  }
}
