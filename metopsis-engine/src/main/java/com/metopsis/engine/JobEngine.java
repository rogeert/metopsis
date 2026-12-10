package com.metopsis.engine;

import com.metopsis.core.command.LogLevel;
import com.metopsis.engine.task.TaskRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs jobs in this process: dependencies, resource pools, priorities, retries, timeouts and
 * cancellation. Jobs live in memory; to keep a history, save them from a {@link JobListener}.
 *
 * <pre>{@code
 * try (JobEngine engine = JobEngine.builder()
 *         .tasks(TaskRegistry.withBuiltIns(ffmpeg))
 *         .pool("nvenc", 3)
 *         .build()) {
 *   engine.subscribe(event -> repository.save(event.job()));
 *   List<Job> jobs = engine.submit(HlsJobs.graph(plan, "title-4335"));
 *   engine.whenDone(jobs.getLast().id()).join();
 * }
 * }</pre>
 *
 * <p>A dispatcher thread takes the best due job of a pool with a free permit from the {@link
 * ReadyQueue}; every job runs on its own virtual thread ({@link JobRunner}). There is no restore
 * after a restart: a half-run FFmpeg job cannot be resumed, so {@link #close()} fails what it stops.
 */
public final class JobEngine implements AutoCloseable {

  private static final Logger LOG = LoggerFactory.getLogger(JobEngine.class);

  /** The logger of the engine's own lines in a job's log. */
  static final String ENGINE_LOGGER = "com.metopsis.engine";

  private static final Duration LISTENER_DRAIN = Duration.ofSeconds(10);
  private static final Duration STOP_WAIT = Duration.ofSeconds(60);

  private final EngineConfig config;
  private final TaskRegistry tasks;
  private final Pools pools;
  private final EventPublisher events = new EventPublisher();
  private final LogTails logs;
  private final JobTable table;
  private final DependencyTracker dependencies;
  private final ReadyQueue ready;
  private final Map<JobId, JobRunner> running = new ConcurrentHashMap<>();
  /** Starting a job and cancelling one are atomic with respect to each other. */
  private final Object launchLock = new Object();
  private final AtomicBoolean stopping = new AtomicBoolean();
  /** Submits hold it shared; close() takes it exclusively to flip {@code stopping}. */
  private final ReentrantReadWriteLock lifecycle = new ReentrantReadWriteLock();
  private final Thread dispatcher;

  private JobEngine(EngineConfig config, TaskRegistry tasks) {
    this.config = config;
    this.tasks = tasks;
    this.pools = new Pools(config.pools());
    this.logs = new LogTails(config.logLinesPerJob());
    this.table = new JobTable(config.maxFinishedJobs(), events, logs::remove);
    this.dependencies = new DependencyTracker(table);
    this.ready = new ReadyQueue(config.clock(), config.agingStep());
    this.dispatcher = Thread.ofVirtual().name("metopsis-dispatcher").unstarted(this::dispatch);
  }

  public static Builder builder() {
    return new Builder();
  }

  // ---- submitting ------------------------------------------------------------------------------

  /**
   * Submits a graph. Jobs without pending dependencies are queued immediately.
   *
   * @return snapshots of the created jobs, in the graph's topological order, taken right after
   *     submission; dispatching runs concurrently, so a root job may already be RUNNING
   * @throws JobRejectedException for an unknown pool or a payload without handler
   * @throws EngineStoppedException after {@link #close()} started
   */
  public List<Job> submit(JobGraph graph) {
    // held across the insert: close() then sees every job a submit that got in has created
    lifecycle.readLock().lock();
    try {
      return submitWhileRunning(graph);
    } finally {
      lifecycle.readLock().unlock();
    }
  }

  private List<Job> submitWhileRunning(JobGraph graph) {
    requireRunning();
    graph.nodes().forEach(n -> validate(n.spec()));
    Instant now = now();
    Map<String, JobId> ids = new HashMap<>();
    graph.nodes().forEach(n -> ids.put(n.key(), JobId.random()));
    List<Job> jobs = new ArrayList<>();
    for (JobGraph.Node node : graph.nodes()) {
      Set<JobId> deps = new HashSet<>(node.external());
      node.dependsOn().forEach(key -> deps.add(ids.get(key)));
      jobs.add(Job.create(ids.get(node.key()), graph.group(), node.spec(), deps, now));
    }
    table.insert(jobs);
    offerQueued(jobs);
    // dependencies on earlier jobs may already be settled
    Map<JobId, Job> resolved = new HashMap<>();
    dependencies.resolve(jobs.stream().filter(j -> j.status() == JobStatus.WAITING).map(Job::id).toList(), now)
        .forEach(j -> resolved.put(j.id(), j));
    offerQueued(resolved.values());
    // the newest state: a skipped job may already be forgotten (maxFinishedJobs)
    return jobs.stream().map(j -> table.find(j.id()).orElse(resolved.getOrDefault(j.id(), j))).toList();
  }

  public Job submit(JobSpec spec) {
    return submit(JobGraph.single(spec)).getFirst();
  }

  /**
   * Submits a copy of a finished job's spec as a new job in the same group (a manual retry, with
   * a fresh attempt budget). The copy has no dependencies: they were satisfied when the original
   * ran, or, for a skipped job, the failed dependency should be resubmitted first.
   *
   * @throws UnknownJobException if the job does not exist
   * @throws JobNotFinishedException if the job has not finished yet
   */
  public Job resubmit(JobId id) {
    Job original = table.find(id).orElseThrow(() -> new UnknownJobException(id));
    if (!original.status().isTerminal()) {
      throw new JobNotFinishedException(id, original.status());
    }
    JobGraph graph =
        original.group()
            .map(g -> JobGraph.builder(g).add(original.spec().name(), original.spec()).build())
            .orElseGet(() -> JobGraph.single(original.spec()));
    return submit(graph).getFirst();
  }

  // ---- controlling -----------------------------------------------------------------------------

  /**
   * Cancels a job. Waiting and queued jobs are cancelled at once; a running job is interrupted
   * (FFmpeg is stopped gracefully) and becomes CANCELLED when its task returns. Dependents are
   * skipped.
   *
   * @return false if the job does not exist or has already finished
   */
  public boolean cancel(JobId id) {
    Instant now = now();
    Optional<Job> cancelled;
    synchronized (launchLock) {
      JobRunner runner = running.get(id);
      // a runner settling its outcome is still registered: only a RUNNING job can be stopped
      if (runner != null && table.find(id).map(j -> j.status() == JobStatus.RUNNING).orElse(false)) {
        // false when the attempt has already ended (or timed out): its outcome stands
        return runner.stop(JobRunner.StopReason.CANCEL);
      }
      cancelled =
          table.update(id, j -> j.status() == JobStatus.WAITING || j.status() == JobStatus.QUEUED
              ? Optional.of(j.cancel(now, "cancelled"))
              : Optional.empty());
    }
    cancelled.ifPresent(j -> {
      ready.remove(id);
      offerQueued(dependencies.settled(id, now));
    });
    return cancelled.isPresent();
  }

  /**
   * Cancels every unfinished job of a group; returns how many. Jobs that have not started are
   * cancelled before running ones are stopped, so they read "cancelled" rather than skipped.
   */
  public int cancelGroup(String group) {
    return (int) table.query(JobQuery.active().withGroup(group).withLimit(Integer.MAX_VALUE)).stream()
        .sorted(Comparator.comparing(j -> j.status() == JobStatus.RUNNING))
        .filter(j -> cancel(j.id()))
        .count();
  }

  // ---- reading ---------------------------------------------------------------------------------

  public Optional<Job> find(JobId id) {
    return table.find(id);
  }

  /** Jobs in memory matching {@code query}, newest first. */
  public List<Job> query(JobQuery query) {
    return table.query(query);
  }

  /** The job's log tail: lines with a sequence greater than {@code after} (0 for all), oldest first. */
  public List<JobLogLine> log(JobId id, long after) {
    return logs.after(id, after);
  }

  /**
   * Completes with the job once it has finished.
   *
   * @return a future failed with {@link UnknownJobException} if the job is not in memory
   */
  public CompletableFuture<Job> whenDone(JobId id) {
    return table.whenDone(id);
  }

  /** Permits in use per pool. */
  public List<PoolUsage> pools() {
    return pools.usage();
  }

  public EngineConfig config() {
    return config;
  }

  /** True until {@link #close()} begins. */
  public boolean isRunning() {
    return !stopping.get();
  }

  /** Registers a listener; see {@link JobListener} for its guarantees. */
  public Subscription subscribe(JobListener listener) {
    return events.subscribe(Objects.requireNonNull(listener));
  }

  // ---- stopping --------------------------------------------------------------------------------

  /**
   * Stops starting jobs, lets running ones finish for up to {@link EngineConfig#shutdownGrace()},
   * then stops the rest. Every job still unfinished becomes FAILED ("engine stopped before the job
   * finished"), and listeners receive those events before this returns.
   */
  @Override
  public void close() {
    lifecycle.writeLock().lock();
    try {
      if (!stopping.compareAndSet(false, true)) {
        return;
      }
    } finally {
      lifecycle.writeLock().unlock();
    }
    // an interrupted caller still gets the documented guarantee: wait, then restore the flag
    boolean interrupted = Thread.interrupted();
    try {
      stop();
    } finally {
      if (interrupted) {
        Thread.currentThread().interrupt();
      }
    }
  }

  private void stop() {
    ready.close();
    awaitThread(dispatcher);
    long deadline = System.nanoTime() + config.shutdownGrace().toNanos();
    for (JobRunner runner : List.copyOf(running.values())) {
      runner.await(Duration.ofNanos(Math.max(0, deadline - System.nanoTime())));
    }
    List<JobRunner> unfinished = List.copyOf(running.values());
    if (!unfinished.isEmpty()) {
      LOG.info("Stopping {} running job(s)", unfinished.size());
      unfinished.forEach(r -> r.stop(JobRunner.StopReason.SHUTDOWN));
      unfinished.forEach(r -> r.await(STOP_WAIT));
    }
    Instant now = now();
    for (Job job : table.unfinished()) {
      table.update(job.id(), j -> j.status().isTerminal() ? Optional.empty() : Optional.of(j.abort(now, JobRunner.SHUTDOWN_REASON)));
    }
    events.close(LISTENER_DRAIN);
    LOG.info("Job engine stopped");
  }

  // ---- dispatching -----------------------------------------------------------------------------

  private void dispatch() {
    try {
      while (true) {
        Optional<Job> next = ready.take(pools::hasRoom);
        if (next.isEmpty()) {
          return;
        }
        launch(next.get().id());
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (RuntimeException e) {
      LOG.error("Job dispatcher died; no further jobs will start", e);
    }
  }

  private void launch(JobId id) {
    synchronized (launchLock) {
      Instant now = now();
      Optional<Job> started = table.update(id, j -> j.isRunnable(now) ? Optional.of(j.start(now)) : Optional.empty());
      if (started.isEmpty()) {
        return; // cancelled while queued
      }
      Job job = started.get();
      pools.acquire(job.spec().pool());
      JobRunner runner = new JobRunner(job, tasks, config.progressInterval(), host);
      running.put(id, runner);
      LOG.debug("Starting {} '{}' (attempt {})", id, job.spec().name(), job.attempt());
      runner.start();
    }
  }

  private final JobRunner.Host host = new JobRunner.Host() {
    @Override
    public void progress(JobId id, JobProgress progress) {
      Instant now = now();
      table.update(id, j -> j.status() == JobStatus.RUNNING ? Optional.of(j.withProgress(now, progress)) : Optional.empty());
    }

    @Override
    public void log(Job job, String logger, LogLevel level, String message) {
      events.publishLog(job.id(), logs.append(job.id(), job.attempt(), now(), level, logger, message));
    }

    @Override
    public void finished(JobRunner runner, Outcome outcome) {
      settle(runner, outcome);
    }
  };

  /** Records how an attempt ended. The permit is freed first, so a finished job never holds one. */
  private void settle(JobRunner runner, Outcome outcome) {
    Job job = runner.job();
    pools.release(job.spec().pool());
    ready.signal();
    try {
      host.log(job, ENGINE_LOGGER, outcome.level(), outcome.describe(job));
      Instant now = now();
      table.update(job.id(), j -> j.status() == JobStatus.RUNNING ? Optional.of(outcome.applyTo(j, now)) : Optional.empty())
          .ifPresent(after -> afterAttempt(after, now));
    } catch (RuntimeException e) {
      LOG.error("Could not record the outcome of job {}", job.id(), e);
    } finally {
      // this runner only: a quick retry may already have registered the next attempt's
      running.remove(job.id(), runner);
    }
  }

  private void afterAttempt(Job job, Instant now) {
    if (stopping.get()) {
      return; // close() fails everything still unfinished; nothing new may start
    }
    switch (job.status()) {
      case QUEUED -> {
        LOG.info("Job {} '{}' attempt {} failed, retrying at {}: {}",
            job.id(), job.spec().name(), job.attempt(), job.notBefore().orElse(now), job.error().orElse(""));
        ready.offer(job);
      }
      case FAILED -> {
        LOG.warn("Job {} '{}' failed after {} attempt(s): {}", job.id(), job.spec().name(), job.attempt(), job.error().orElse(""));
        offerQueued(dependencies.settled(job.id(), now));
      }
      case SUCCEEDED, CANCELLED, SKIPPED -> offerQueued(dependencies.settled(job.id(), now));
      case WAITING, RUNNING -> throw new IllegalStateException("not an attempt's end: " + job.status());
    }
  }

  // ---- misc ------------------------------------------------------------------------------------

  private void offerQueued(Collection<Job> jobs) {
    jobs.stream().filter(j -> j.status() == JobStatus.QUEUED).forEach(ready::offer);
  }

  private void validate(JobSpec spec) {
    if (!pools.exists(spec.pool())) {
      throw new JobRejectedException("Unknown pool '" + spec.pool() + "' for job '" + spec.name() + "'; configured: " + pools.names());
    }
    if (!tasks.supports(spec.payload())) {
      throw new JobRejectedException("No handler registered for task type '" + spec.payload().type() + "'");
    }
  }

  private void requireRunning() {
    if (stopping.get()) {
      throw new EngineStoppedException();
    }
  }

  private Instant now() {
    return config.clock().instant();
  }

  private static void awaitThread(Thread thread) {
    try {
      thread.join(STOP_WAIT);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  /** Configures and starts a {@link JobEngine}. */
  public static final class Builder {

    private TaskRegistry tasks;
    private final Map<String, Integer> pools = new HashMap<>();
    private int maxFinishedJobs = 1_000;
    private int logLinesPerJob = 500;
    private Duration agingStep = Duration.ofMinutes(1);
    private Duration progressInterval = Duration.ofMillis(250);
    private Duration shutdownGrace = Duration.ofSeconds(30);
    private Clock clock = Clock.systemUTC();

    private Builder() {
      int cores = Runtime.getRuntime().availableProcessors();
      pools.put(JobSpec.DEFAULT_POOL, Math.max(1, cores / 2));
      pools.put("cpu", 1);
    }

    /** The task handlers; required. */
    public Builder tasks(TaskRegistry value) {
      this.tasks = Objects.requireNonNull(value);
      return this;
    }

    /**
     * Adds or resizes a pool. Defaults: {@code default} with half the cores and {@code cpu} with one
     * permit (software video encodes).
     */
    public Builder pool(String name, int permits) {
      pools.put(Objects.requireNonNull(name), permits);
      return this;
    }

    /** Finished jobs kept in memory, oldest forgotten first; default 1000. */
    public Builder maxFinishedJobs(int value) {
      this.maxFinishedJobs = value;
      return this;
    }

    /** Lines kept per job log; default 500. */
    public Builder logLinesPerJob(int value) {
      this.logLinesPerJob = value;
      return this;
    }

    /** A queued job gains one priority point per step waited; default one minute. */
    public Builder agingStep(Duration value) {
      this.agingStep = Objects.requireNonNull(value);
      return this;
    }

    /** Minimum interval between progress events per job; default 250 ms. */
    public Builder progressInterval(Duration value) {
      this.progressInterval = Objects.requireNonNull(value);
      return this;
    }

    /** How long {@link JobEngine#close()} lets running jobs finish; default 30 s. */
    public Builder shutdownGrace(Duration value) {
      this.shutdownGrace = Objects.requireNonNull(value);
      return this;
    }

    public Builder clock(Clock value) {
      this.clock = Objects.requireNonNull(value);
      return this;
    }

    /** Builds the engine and starts dispatching. Close it to stop. */
    public JobEngine build() {
      if (tasks == null) {
        throw new IllegalStateException("tasks(...) is required");
      }
      EngineConfig config =
          new EngineConfig(pools, maxFinishedJobs, logLinesPerJob, agingStep, progressInterval, shutdownGrace, clock);
      JobEngine engine = new JobEngine(config, tasks);
      engine.dispatcher.start();
      LOG.info("Job engine started with pools {}", config.pools());
      return engine;
    }
  }
}
