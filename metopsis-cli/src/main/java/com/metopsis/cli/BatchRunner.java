package com.metopsis.cli;

import com.metopsis.engine.Job;
import com.metopsis.engine.JobEngine;
import com.metopsis.engine.JobSpec;
import com.metopsis.engine.JobStatus;
import com.metopsis.engine.jobfile.JobFileCompiler;
import com.metopsis.engine.task.TaskRegistry;
import java.io.PrintStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/** Runs a compiled job file on an in-process engine and reports. */
final class BatchRunner {

  private static final Duration CANCEL_WAIT = Duration.ofSeconds(30);
  /** The engine's own pools, sized by default. */
  private static final Set<String> DEFAULT_POOLS = Set.of(JobSpec.DEFAULT_POOL, "cpu");

  private final Environment env;
  private final Map<String, Integer> pools;
  private final ProgressView view;
  private final PrintStream err;

  /** @param pools pool sizes given on the command line, over the engine's defaults */
  BatchRunner(Environment env, Map<String, Integer> pools, ProgressView view, PrintStream err) {
    this.env = env;
    this.pools = Map.copyOf(pools);
    this.view = view;
    this.err = err;
  }

  int run(JobFileCompiler.Compilation compilation) throws InterruptedException {
    JobEngine.Builder builder =
        JobEngine.builder()
            .tasks(TaskRegistry.withBuiltIns(env.ffmpeg()))
            // every job of the batch stays readable for the summary
            .maxFinishedJobs(Math.max(1_000, compilation.graph().nodes().size()));
    pools.forEach(builder::pool);
    for (String pool : compilation.pools()) {
      if (!DEFAULT_POOLS.contains(pool) && !pools.containsKey(pool)) {
        err.println("note: pool '" + pool + "' is not configured; using 1 permit (size it with --pool " + pool + "=N)");
        builder.pool(pool, 1);
      }
    }
    AtomicBoolean interrupted = new AtomicBoolean();
    try (JobEngine engine = builder.build()) {
      engine.subscribe(view::onEvent);
      List<Job> jobs = engine.submit(compilation.graph());
      view.start(jobs);
      Thread hook = Thread.ofPlatform().name("metopsis-cli-interrupt").unstarted(() -> {
        interrupted.set(true);
        view.note("interrupted: cancelling running jobs" + view.glyphs().ellipsis());
        jobs.forEach(j -> engine.cancel(j.id()));
        awaitAll(engine, jobs, CANCEL_WAIT);
        view.stop();
        view.summary(current(engine, jobs));
        Runtime.getRuntime().halt(ExitCodes.INTERRUPTED);
      });
      Runtime.getRuntime().addShutdownHook(hook);
      try {
        awaitAll(engine, jobs, null);
      } finally {
        try {
          Runtime.getRuntime().removeShutdownHook(hook);
        } catch (IllegalStateException alreadyShuttingDown) {
          // the hook owns the exit now
          Thread.currentThread().join();
        }
      }
      view.stop();
      List<Job> done = current(engine, jobs);
      view.summary(done);
      boolean allSucceeded = done.stream().allMatch(j -> j.status() == JobStatus.SUCCEEDED);
      return interrupted.get() ? ExitCodes.INTERRUPTED : allSucceeded ? ExitCodes.OK : ExitCodes.JOBS_FAILED;
    }
  }

  private static List<Job> current(JobEngine engine, List<Job> jobs) {
    List<Job> out = new ArrayList<>();
    jobs.forEach(j -> out.add(engine.find(j.id()).orElse(j)));
    return out;
  }

  /** Waits for every job to finish; {@code limit} null waits forever. */
  private static void awaitAll(JobEngine engine, List<Job> jobs, Duration limit) {
    CompletableFuture<?>[] futures = jobs.stream().map(j -> engine.whenDone(j.id())).toArray(CompletableFuture[]::new);
    CompletableFuture<Void> all = CompletableFuture.allOf(futures);
    try {
      if (limit == null) {
        all.join();
      } else {
        all.get(limit.toMillis(), TimeUnit.MILLISECONDS);
      }
    } catch (TimeoutException | java.util.concurrent.ExecutionException e) {
      // report what we have
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
