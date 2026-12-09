package com.metopsis.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.engine.TestTasks.FailThenGate;
import com.metopsis.engine.TestTasks.Flaky;
import com.metopsis.engine.TestTasks.Gate;
import com.metopsis.engine.TestTasks.Sleep;
import com.metopsis.engine.task.WriteFileTask;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

class JobEngineTest {

  private static JobEngine.Builder engine(TestTasks t) {
    return JobEngine.builder()
        .tasks(t.registry())
        .pool("default", 4)
        .pool("small", 1)
        .pool("pair", 2)
        .progressInterval(Duration.ZERO)
        .shutdownGrace(Duration.ofMillis(200));
  }

  private static Job await(JobEngine engine, Job job) throws Exception {
    return engine.whenDone(job.id()).get(15, TimeUnit.SECONDS);
  }

  private static JobSpec sleep(String name, long millis) {
    return JobSpec.of(name, new Sleep(name, Duration.ofMillis(millis)));
  }

  private static void waitFor(BooleanSupplier condition) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    while (!condition.getAsBoolean()) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError("condition not met");
      }
      Thread.sleep(10);
    }
  }

  // ---- scheduling ------------------------------------------------------------------------------

  @Test
  void dependenciesRunInOrder() throws Exception {
    TestTasks t = new TestTasks();
    try (JobEngine engine = engine(t).build()) {
      List<Job> jobs =
          engine.submit(
              JobGraph.builder("g")
                  .add("c", sleep("c", 30), "b")
                  .add("b", sleep("b", 30), "a")
                  .add("a", sleep("a", 30))
                  .build());
      // the root may already have started: snapshots are taken right after submission
      assertTrue(Set.of(JobStatus.QUEUED, JobStatus.RUNNING, JobStatus.SUCCEEDED).contains(jobs.get(0).status()));
      assertEquals(List.of(JobStatus.WAITING, JobStatus.WAITING), jobs.subList(1, 3).stream().map(Job::status).toList());
      assertEquals(JobStatus.SUCCEEDED, await(engine, jobs.getLast()).status());
      assertEquals(List.of("a", "b", "c"), t.finished);
    }
  }

  @Test
  void aScheduledJobStartsAtItsTimeAndADependentNotBeforeItsOwn() throws Exception {
    TestTasks t = new TestTasks();
    try (JobEngine engine = engine(t).build()) {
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
      assertEquals(Optional.of(at), jobs.get(0).notBefore(), "runnable from its scheduled start");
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
    try (JobEngine engine = engine(t).build()) {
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
  void aWaitingJobWhoseDependencyIsUnknownIsSkippedNotLeftWaiting() throws Exception {
    TestTasks t = new TestTasks();
    JobId vanished = JobId.random();
    try (JobEngine engine = engine(t).build()) {
      Job job = engine.submit(JobGraph.builder("g").addAfter("y", sleep("y", 10), Set.of(vanished)).build()).getFirst();
      assertEquals(JobStatus.SKIPPED, job.status());
      assertEquals(Optional.of("dependency " + vanished + " no longer exists"), job.error());
      assertEquals(List.of(), t.started);
    }
  }

  @Test
  void poolBoundsConcurrencyAndAFinishedJobHoldsNoPermit() throws Exception {
    TestTasks t = new TestTasks();
    try (JobEngine engine = engine(t).build()) {
      JobGraph.Builder b = JobGraph.builder();
      for (int i = 0; i < 6; i++) {
        b.add("p" + i, sleep("p" + i, 120).withPool("pair"));
      }
      List<Job> jobs = engine.submit(b.build());
      for (Job j : jobs) {
        assertEquals(JobStatus.SUCCEEDED, await(engine, j).status());
      }
      assertEquals(2, t.maxConcurrent.get());
      assertTrue(engine.pools().stream().allMatch(p -> p.inUse() == 0), engine.pools().toString());
    }
  }

  @Test
  void higherPriorityRunsFirst() throws Exception {
    TestTasks t = new TestTasks();
    try (JobEngine engine = engine(t).build()) {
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
  void rejectsInvalidSubmissions() {
    TestTasks t = new TestTasks();
    try (JobEngine engine = engine(t).build()) {
      JobRejectedException pool = assertThrows(JobRejectedException.class, () -> engine.submit(sleep("x", 1).withPool("gpu")));
      assertEquals("Unknown pool 'gpu' for job 'x'; configured: [cpu, default, pair, small]", pool.getMessage());
      assertThrows(JobRejectedException.class, () -> engine.submit(JobSpec.of("x", new WriteFileTask(Path.of("/tmp/x"), ""))));
      assertThrows(IllegalArgumentException.class,
          () -> JobGraph.builder().add("a", sleep("a", 1), "b").add("b", sleep("b", 1), "a").build());
      assertThrows(IllegalArgumentException.class, () -> JobGraph.builder().add("a", sleep("a", 1), "missing").build());
      assertEquals(List.of(), engine.query(JobQuery.all()), "a rejected graph leaves nothing behind");
    }
  }

  @Test
  void transitionsAreValidated() {
    Job queued = Job.create(JobId.random(), Optional.empty(), sleep("x", 1), Set.of(), Instant.now());
    assertThrows(IllegalJobTransitionException.class, () -> queued.succeed(Instant.now()));
    Job running = queued.start(Instant.now());
    assertEquals(1, running.attempt());
    assertEquals(queued.version() + 1, running.version());
    assertThrows(IllegalJobTransitionException.class, () -> running.queue(Instant.now()));
    assertThrows(IllegalJobTransitionException.class, () -> running.succeed(Instant.now()).abort(Instant.now(), "x"));
  }

  // ---- failures, cancel, timeout ----------------------------------------------------------------

  @Test
  void retriesWithBackoffUntilSuccess() throws Exception {
    TestTasks t = new TestTasks();
    List<String> events = new CopyOnWriteArrayList<>();
    try (JobEngine engine = engine(t).build()) {
      engine.subscribe(e -> events.add(e.type()));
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
    try (JobEngine engine = engine(t).build()) {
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
      Job c = await(engine, named(jobs, "c"));
      assertEquals(JobStatus.SKIPPED, c.status());
      assertEquals(Optional.of("dependency 'b' skipped"), c.error());
      assertEquals(JobStatus.SUCCEEDED, await(engine, named(jobs, "independent")).status());
    }
  }

  private static Job named(List<Job> jobs, String name) {
    return jobs.stream().filter(j -> j.spec().name().equals(name)).findFirst().orElseThrow();
  }

  @Test
  void cancelInterruptsRunningJobsAndSkipsDependents() throws Exception {
    TestTasks t = new TestTasks();
    try (JobEngine engine = engine(t).build()) {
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
  void cancellingAQueuedJobNeverStartsIt() throws Exception {
    TestTasks t = new TestTasks();
    try (JobEngine engine = engine(t).build()) {
      Job blocker = engine.submit(JobSpec.of("blocker", new Gate("blocker")).withPool("small"));
      waitFor(() -> t.started.contains("blocker"));
      Job queued = engine.submit(sleep("queued", 10).withPool("small"));
      assertTrue(engine.cancel(queued.id()));
      assertEquals(JobStatus.CANCELLED, engine.find(queued.id()).orElseThrow().status());
      t.release("blocker");
      await(engine, blocker);
      Job next = await(engine, engine.submit(sleep("next", 10).withPool("small")));
      assertEquals(JobStatus.SUCCEEDED, next.status());
      assertEquals(List.of("blocker", "next"), t.started);
    }
  }

  @Test
  void cancelGroupCancelsEveryUnfinishedJobOfIt() throws Exception {
    TestTasks t = new TestTasks();
    try (JobEngine engine = engine(t).build()) {
      List<Job> jobs = engine.submit(JobGraph.builder("movie").add("a", JobSpec.of("a", new Gate("a"))).add("b", sleep("b", 10), "a").build());
      Job other = engine.submit(JobSpec.of("other", new Gate("other")));
      waitFor(() -> t.started.contains("a"));
      assertEquals(2, engine.cancelGroup("movie"));
      assertEquals(JobStatus.CANCELLED, await(engine, jobs.get(0)).status());
      assertEquals(JobStatus.CANCELLED, await(engine, jobs.get(1)).status());
      assertEquals(JobStatus.RUNNING, engine.find(other.id()).orElseThrow().status());
      t.release("other");
    }
  }

  @Test
  void timeoutFailsTheAttempt() throws Exception {
    TestTasks t = new TestTasks();
    try (JobEngine engine = engine(t).build()) {
      Job job = engine.submit(sleep("slow", 20_000).withTimeout(Duration.ofMillis(200)));
      Job done = await(engine, job);
      assertEquals(JobStatus.FAILED, done.status());
      assertEquals(Optional.of("timed out after PT0.2S"), done.error());
    }
  }

  @RepeatedTest(300)
  void dependencyAndCancelUnderStress() throws Exception {
    TestTasks t = new TestTasks();
    try (JobEngine engine = engine(t).build()) {
      List<Job> jobs = engine.submit(JobGraph.builder("s").add("a", sleep("a", 1)).add("b", sleep("b", 1), "a").add("c", sleep("c", 1), "b").build());
      engine.cancel(jobs.get(1).id());
      Job c = await(engine, jobs.get(2));
      assertTrue(c.status() == JobStatus.SKIPPED || c.status() == JobStatus.SUCCEEDED, c.toString());
      Job b = await(engine, jobs.get(1));
      assertEquals(c.status() == JobStatus.SUCCEEDED, b.status() == JobStatus.SUCCEEDED, b + " / " + c);
      assertEquals(JobStatus.SUCCEEDED, await(engine, jobs.get(0)).status());
      assertTrue(engine.pools().stream().allMatch(p -> p.inUse() == 0));
    }
  }

  /** A zero-backoff retry starts its next attempt before the previous runner has settled. */
  @RepeatedTest(100)
  void cancelReachesTheSecondAttemptOfAZeroBackoffRetry() throws Exception {
    TestTasks t = new TestTasks();
    try (JobEngine engine = engine(t).build()) {
      Job job =
          engine.submit(
              JobSpec.of("retry", new FailThenGate("retry"))
                  .withRetry(RetryPolicy.attempts(3).withBackoff(Duration.ZERO, Duration.ZERO)));
      waitFor(() -> t.started.contains("retry"));
      assertTrue(engine.cancel(job.id()));
      Job done = await(engine, job);
      assertEquals(JobStatus.CANCELLED, done.status());
      assertEquals(2, done.attempt());
      assertTrue(engine.pools().stream().allMatch(p -> p.inUse() == 0));
    }
  }

  @Test
  void cancelOfAFinishedJobReturnsFalse() throws Exception {
    TestTasks t = new TestTasks();
    try (JobEngine engine = engine(t).build()) {
      Job job = engine.submit(sleep("quick", 1));
      assertEquals(JobStatus.SUCCEEDED, await(engine, job).status());
      assertFalse(engine.cancel(job.id()));
      assertEquals(JobStatus.SUCCEEDED, engine.find(job.id()).orElseThrow().status());
    }
  }

  // ---- resubmit, waiting, events, logs -----------------------------------------------------------

  @Test
  void resubmitCopiesAFinishedJobIntoTheSameGroup() throws Exception {
    TestTasks t = new TestTasks();
    try (JobEngine engine = engine(t).build()) {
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
  void whenDoneNeverMissesAJobThatFinishesWhileItRegisters() throws Exception {
    TestTasks t = new TestTasks();
    try (JobEngine engine = engine(t).build()) {
      for (int round = 0; round < 300; round++) {
        Job job = engine.submit(JobSpec.of("f" + round, new Flaky("f" + round, 0)));
        assertEquals(JobStatus.SUCCEEDED, engine.whenDone(job.id()).get(5, TimeUnit.SECONDS).status());
      }
      ExecutionException unknown = assertThrows(ExecutionException.class, () -> engine.whenDone(JobId.random()).get());
      assertTrue(unknown.getCause() instanceof UnknownJobException);
    }
  }

  @Test
  void eventsDescribeTheLifecycleInOrder() throws Exception {
    TestTasks t = new TestTasks();
    List<String> types = new CopyOnWriteArrayList<>();
    try (JobEngine engine = engine(t).build()) {
      engine.subscribe(e -> types.add(e.type()));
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
  void aSlowListenerDelaysNeitherJobsNorOtherListeners() throws Exception {
    TestTasks t = new TestTasks();
    CountDownLatch unblock = new CountDownLatch(1);
    List<String> slow = new CopyOnWriteArrayList<>();
    List<String> fast = new CopyOnWriteArrayList<>();
    try (JobEngine engine = engine(t).build()) {
      engine.subscribe(e -> {
        try {
          unblock.await();
        } catch (InterruptedException ex) {
          Thread.currentThread().interrupt();
        }
        slow.add(e.type() + " " + e.job().spec().name());
      });
      engine.subscribe(e -> fast.add(e.type() + " " + e.job().spec().name()));
      List<Job> jobs = engine.submit(JobGraph.builder().add("a", sleep("a", 10)).add("b", sleep("b", 10), "a").build());
      assertEquals(JobStatus.SUCCEEDED, await(engine, jobs.get(1)).status());
      waitFor(() -> fast.contains("job-succeeded b"));
      assertEquals(List.of(), slow);
      unblock.countDown();
      waitFor(() -> slow.contains("job-succeeded b"));
      // the slow one still sees everything, in the same order
      waitFor(() -> slow.size() == fast.size());
      assertEquals(fast, slow);
    }
  }

  @Test
  void aFailingListenerDoesNotStopDelivery() throws Exception {
    TestTasks t = new TestTasks();
    List<String> seen = new CopyOnWriteArrayList<>();
    try (JobEngine engine = engine(t).build()) {
      engine.subscribe(e -> {
        seen.add(e.type());
        throw new IllegalStateException("listener bug");
      });
      await(engine, engine.submit(sleep("s", 10)));
      waitFor(() -> seen.contains("job-succeeded"));
    }
  }

  @Test
  void aClosedSubscriptionReceivesNothingMore() throws Exception {
    TestTasks t = new TestTasks();
    List<String> seen = new CopyOnWriteArrayList<>();
    try (JobEngine engine = engine(t).build()) {
      Subscription subscription = engine.subscribe(e -> seen.add(e.job().spec().name()));
      await(engine, engine.submit(sleep("first", 10)));
      waitFor(() -> seen.size() >= 4);
      subscription.close();
      int before = seen.size();
      await(engine, engine.submit(sleep("second", 10)));
      Thread.sleep(50);
      assertEquals(before, seen.size());
      assertFalse(seen.contains("second"));
    }
  }

  @Test
  void logTailKeepsLinesOfEveryAttemptInOrderAndListenersGetThem() throws Exception {
    TestTasks t = new TestTasks();
    List<String> heard = new CopyOnWriteArrayList<>();
    try (JobEngine engine = engine(t).build()) {
      engine.subscribe(new JobListener() {
        @Override
        public void onEvent(JobEvent event) {}

        @Override
        public void onLog(JobId job, JobLogLine line) {
          heard.add(line.message());
        }
      });
      Job job = engine.submit(
          JobSpec.of("x", new Flaky("x", 1)).withRetry(RetryPolicy.attempts(2).withBackoff(Duration.ofMillis(10), Duration.ofMillis(10))));
      assertEquals(JobStatus.SUCCEEDED, await(engine, job).status());

      List<JobLogLine> log = engine.log(job.id(), 0);
      List<String> expected =
          List.of(
              "attempt 1 started",
              "x execution 1",
              "boom #1",
              "attempt 1 failed: IllegalStateException: boom #1",
              "attempt 2 started",
              "x execution 2",
              "succeeded");
      assertEquals(expected, log.stream().map(JobLogLine::message).toList());
      assertEquals(List.of(1, 1, 1, 1, 2, 2, 2), log.stream().map(JobLogLine::attempt).toList());
      assertEquals(List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L), log.stream().map(JobLogLine::sequence).toList());
      assertEquals(
          List.of("com.metopsis.engine", "com.metopsis.engine.task.flaky", "com.metopsis.engine.task.flaky", "com.metopsis.engine"),
          log.subList(0, 4).stream().map(JobLogLine::logger).toList());
      assertEquals(List.of("x execution 2", "succeeded"), engine.log(job.id(), 5).stream().map(JobLogLine::message).toList());
      assertEquals(List.of(), engine.log(JobId.random(), 0));
      waitFor(() -> heard.size() == expected.size());
      assertEquals(expected, heard);
    }
  }

  // ---- memory limit -----------------------------------------------------------------------------

  @Test
  void forgetsTheOldestFinishedJobsBeyondTheLimit() throws Exception {
    TestTasks t = new TestTasks();
    try (JobEngine engine = engine(t).maxFinishedJobs(2).build()) {
      Job first = await(engine, engine.submit(sleep("1", 1)));
      Job second = await(engine, engine.submit(sleep("2", 1)));
      Job third = await(engine, engine.submit(sleep("3", 1)));
      assertTrue(engine.find(first.id()).isEmpty(), "the oldest finished job is forgotten");
      assertEquals(List.of(), engine.log(first.id(), 0), "with its log");
      assertTrue(engine.find(second.id()).isPresent());
      assertTrue(engine.find(third.id()).isPresent());
    }
  }

  @Test
  void neverForgetsAJobAnUnfinishedOneDependsOnNorAnUnfinishedJob() throws Exception {
    TestTasks t = new TestTasks();
    try (JobEngine engine = engine(t).maxFinishedJobs(0).build()) {
      List<Job> jobs = engine.submit(JobGraph.builder("g").add("a", sleep("a", 1)).add("b", JobSpec.of("b", new Gate("b")), "a").build());
      waitFor(() -> t.started.contains("b"));
      // a finished, but b still runs and depends on it
      assertEquals(JobStatus.SUCCEEDED, engine.find(jobs.get(0).id()).orElseThrow().status());
      assertEquals(JobStatus.RUNNING, engine.find(jobs.get(1).id()).orElseThrow().status());
      var done = engine.whenDone(jobs.get(1).id());
      t.release("b");
      assertEquals(JobStatus.SUCCEEDED, done.get(5, TimeUnit.SECONDS).status());
      // both finished: nothing protects them any more
      waitFor(() -> engine.query(JobQuery.all()).isEmpty());
      // a job submitted after its dependency was forgotten is skipped, never left waiting
      Job late = engine.submit(JobGraph.builder("late").addAfter("c", sleep("c", 1), Set.of(jobs.get(0).id())).build()).getFirst();
      assertEquals(JobStatus.SKIPPED, late.status());
    }
  }

  // ---- shutdown ---------------------------------------------------------------------------------

  @Test
  void closeFailsEveryUnfinishedJobAndDeliversThoseEventsFirst() throws Exception {
    TestTasks t = new TestTasks();
    Map<JobId, Job> saved = new java.util.concurrent.ConcurrentHashMap<>();
    JobEngine engine = engine(t).build();
    // a listener as an integrator would write it: keep the newest snapshot per job
    engine.subscribe(e -> saved.merge(e.jobId(), e.job(), (a, b) -> b.version() > a.version() ? b : a));
    List<Job> jobs =
        engine.submit(
            JobGraph.builder("g")
                .add("running", sleep("running", 20_000).withPool("small").withPriority(90))
                .add("queued", sleep("queued", 10).withPool("small"))
                .add("waiting", sleep("waiting", 10), "running")
                .add("later", sleep("later", 10).withStartAt(Instant.now().plusSeconds(3600)))
                .build());
    waitFor(() -> t.started.contains("running"));
    engine.close();
    assertFalse(engine.isRunning());
    for (Job job : jobs) {
      Job last = saved.get(job.id());
      assertEquals(JobStatus.FAILED, last.status(), job.spec().name());
      assertEquals(Optional.of("engine stopped before the job finished"), last.error(), job.spec().name());
      assertEquals(last, engine.find(job.id()).orElseThrow());
    }
    assertEquals(1, saved.get(jobs.get(0).id()).attempt());
    assertEquals(List.of("running"), t.started);
    assertThrows(EngineStoppedException.class, () -> engine.submit(sleep("x", 1)));
    engine.close(); // idempotent
  }

  @Test
  void closeLetsRunningJobsFinishWithinTheGrace() throws Exception {
    TestTasks t = new TestTasks();
    Job job;
    JobEngine engine = engine(t).shutdownGrace(Duration.ofSeconds(10)).build();
    try (engine) {
      job = engine.submit(sleep("short", 300));
      waitFor(() -> t.started.contains("short"));
    }
    assertEquals(JobStatus.SUCCEEDED, engine.find(job.id()).orElseThrow().status());
  }

  @Test
  void closeFromAnInterruptedThreadStillFailsUnfinishedJobsAndKeepsTheFlag() throws Exception {
    TestTasks t = new TestTasks();
    Map<JobId, Job> saved = new java.util.concurrent.ConcurrentHashMap<>();
    JobEngine engine = engine(t).build();
    engine.subscribe(e -> saved.merge(e.jobId(), e.job(), (a, b) -> b.version() > a.version() ? b : a));
    Job running = engine.submit(JobSpec.of("held", new Gate("held")));
    Job queued = engine.submit(sleep("queued", 10).withStartAt(Instant.now().plusSeconds(3600)));
    waitFor(() -> t.started.contains("held"));
    Thread.currentThread().interrupt();
    try {
      engine.close();
      assertTrue(Thread.currentThread().isInterrupted(), "close() must restore the interrupt flag");
    } finally {
      Thread.interrupted();
    }
    for (Job job : List.of(running, queued)) {
      assertEquals(JobStatus.FAILED, saved.get(job.id()).status(), job.spec().name());
    }
  }

  /** Every submit either throws or returns jobs that close() then finishes: none is left behind. */
  @RepeatedTest(50)
  void submitRacingCloseNeverLeavesAnUnfinishedJob() throws Exception {
    TestTasks t = new TestTasks();
    JobEngine engine = engine(t).build();
    List<Job> accepted = new CopyOnWriteArrayList<>();
    CountDownLatch go = new CountDownLatch(1);
    Thread submitter =
        Thread.ofVirtual()
            .start(
                () -> {
                  go.countDown();
                  for (int i = 0; i < 1_000; i++) {
                    try {
                      accepted.add(engine.submit(sleep("s" + i, 5_000)));
                    } catch (EngineStoppedException stopped) {
                      return;
                    }
                  }
                });
    go.await();
    engine.close();
    submitter.join(Duration.ofSeconds(10));
    for (Job job : accepted) {
      assertTrue(engine.find(job.id()).orElseThrow().status().isTerminal(), job.spec().name());
    }
  }
}
