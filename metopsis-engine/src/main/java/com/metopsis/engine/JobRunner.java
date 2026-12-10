package com.metopsis.engine;

import com.metopsis.core.command.LogLevel;
import com.metopsis.core.execution.FFmpegExecutionException;
import com.metopsis.engine.task.TaskContext;
import com.metopsis.engine.task.TaskRegistry;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runs one attempt of a job on its own virtual thread and reports how it ended. Cancel, timeout
 * and shutdown all interrupt the thread: blocking calls such as {@code FFmpeg.run} then stop FFmpeg
 * gracefully and throw. The runner is also the task's {@link TaskContext}.
 */
final class JobRunner implements TaskContext {

  /** What the runner needs from the engine. */
  interface Host {
    void progress(JobId id, JobProgress progress);

    void log(Job job, String logger, LogLevel level, String message);

    /** Called once, on the runner's thread, after the task returned. */
    void finished(JobRunner runner, Outcome outcome);
  }

  /** Why the thread was interrupted. */
  enum StopReason {
    CANCEL,
    TIMEOUT,
    SHUTDOWN
  }

  static final String SHUTDOWN_REASON = "engine stopped before the job finished";

  private final Job job;
  private final TaskRegistry tasks;
  private final Duration progressInterval;
  private final Host host;
  private final Thread thread;
  private final AtomicReference<StopReason> stopReason = new AtomicReference<>();
  /** Guarded by {@code stopReason}: once set, {@link #stop} is refused. */
  private boolean outcomeDecided;
  private final AtomicLong lastProgressNanos = new AtomicLong(Long.MIN_VALUE / 2);

  /** @param job the job as it started this attempt (RUNNING) */
  JobRunner(Job job, TaskRegistry tasks, Duration progressInterval, Host host) {
    this.job = job;
    this.tasks = tasks;
    this.progressInterval = progressInterval;
    this.host = host;
    this.thread = Thread.ofVirtual().name("metopsis-job-" + job.id()).unstarted(this::run);
  }

  Job job() {
    return job;
  }

  void start() {
    thread.start();
  }

  /**
   * Interrupts the task; the first reason wins.
   *
   * @return false when another reason won, or the attempt has already decided its outcome (a stop
   *     then changes nothing: the caller must not report it as done)
   */
  boolean stop(StopReason why) {
    synchronized (stopReason) {
      if (outcomeDecided || !stopReason.compareAndSet(null, why)) {
        return false;
      }
    }
    thread.interrupt();
    return true;
  }

  /** @return whether the thread ended within {@code timeout} */
  boolean await(Duration timeout) {
    try {
      return thread.join(timeout);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  private void run() {
    log(JobEngine.ENGINE_LOGGER, LogLevel.INFO, "attempt " + job.attempt() + " started");
    Thread watchdog = job.spec().timeout().map(this::startWatchdog).orElse(null);
    Throwable failure = null;
    try {
      tasks.execute(job.spec().payload(), this);
    } catch (Throwable t) {
      failure = t;
    } finally {
      if (watchdog != null) {
        watchdog.interrupt();
      }
      Thread.interrupted(); // a late interrupt must not reach the engine's bookkeeping
    }
    host.finished(this, outcome(failure));
  }

  private Outcome outcome(Throwable failure) {
    StopReason reason;
    synchronized (stopReason) {
      outcomeDecided = true;
      reason = stopReason.get();
    }
    if (reason == StopReason.CANCEL) {
      return new Outcome.Cancelled();
    }
    if (failure == null) {
      return new Outcome.Success();
    }
    return switch (reason) {
      case SHUTDOWN -> new Outcome.Aborted(SHUTDOWN_REASON);
      case TIMEOUT -> new Outcome.Failure("timed out after " + job.spec().timeout().map(Duration::toString).orElse("?"));
      case CANCEL -> throw new IllegalStateException("handled above");
      case null -> new Outcome.Failure(describe(failure));
    };
  }

  private Thread startWatchdog(Duration timeout) {
    return Thread.ofVirtual().name("metopsis-timeout-" + job.id()).start(() -> {
      try {
        Thread.sleep(timeout);
        stop(StopReason.TIMEOUT);
      } catch (InterruptedException e) {
        // the job ended first
      }
    });
  }

  static String describe(Throwable t) {
    if (t instanceof FFmpegExecutionException e) {
      return e.getMessage();
    }
    if (t instanceof InterruptedException) {
      return "interrupted";
    }
    String message = t.getMessage();
    return t.getClass().getSimpleName() + (message == null ? "" : ": " + message);
  }

  // ---- TaskContext -----------------------------------------------------------------------------

  @Override
  public JobId jobId() {
    return job.id();
  }

  @Override
  public int attempt() {
    return job.attempt();
  }

  @Override
  public Optional<String> group() {
    return job.group();
  }

  @Override
  public Map<String, String> labels() {
    return job.spec().labels();
  }

  @Override
  public void reportProgress(JobProgress progress) {
    Objects.requireNonNull(progress);
    long now = System.nanoTime();
    long last = lastProgressNanos.get();
    boolean complete = progress.percent().isPresent() && progress.percent().getAsDouble() >= 100.0;
    if ((complete || now - last >= progressInterval.toNanos()) && lastProgressNanos.compareAndSet(last, now)) {
      host.progress(job.id(), progress);
    }
  }

  @Override
  public void log(String logger, LogLevel level, String message) {
    host.log(job, logger, level, message);
  }

  @Override
  public void log(LogLevel level, String message) {
    log("com.metopsis.engine.task." + job.spec().payload().type(), level, message);
  }
}
