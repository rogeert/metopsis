package com.metopsis.jobs;

import com.metopsis.core.command.LogLevel;
import com.metopsis.core.execution.FFmpegExecutionException;
import com.metopsis.jobs.store.ClaimRequest;
import com.metopsis.jobs.store.JobStore;
import com.metopsis.jobs.task.TaskContext;
import com.metopsis.jobs.task.TaskRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs jobs from a {@link JobStore}.
 *
 * <p>Events are a projection of the store's change feed, not of what this engine did: an engine
 * (or a UI node running one with no pools busy) sees every job of the cluster move.
 *
 * <p>One dispatcher thread claims work whenever a pool has a free permit; every job then runs on
 * its own virtual thread, with a heartbeat that renews the lease, enforces the timeout and picks
 * up cancel requests made through the store (by another worker or a UI). All state changes go
 * through compare-and-set on the store, so any number of engines can share one persistent store.
 *
 * <pre>{@code
 * try (JobEngine engine = JobEngine.start(EngineConfig.defaults().withPool("nvenc", 3),
 *         new InMemoryJobStore(), TaskRegistry.withBuiltIns(ffmpeg))) {
 *   engine.addListener(event -> log.info("{} {}", event.type(), event.job().spec().name()));
 *   List<Job> jobs = engine.submit(HlsJobs.graph(plan, "title-4335"));
 *   engine.whenTerminal(jobs.getLast().id()).join();
 * }
 * }</pre>
 */
public final class JobEngine implements AutoCloseable {

  private static final Logger LOG = LoggerFactory.getLogger(JobEngine.class);

  /** Why a running job's thread was interrupted. */
  private enum StopReason {
    CANCEL,
    TIMEOUT,
    SHUTDOWN,
    LOST_LEASE
  }

  private final EngineConfig config;
  private final JobStore store;
  private final TaskRegistry tasks;
  private final EventBus events = new EventBus(this::completeWaiters);
  private final JobLogs logs = new JobLogs(JobLogs.DEFAULT_LINES_PER_JOB, JobLogs.DEFAULT_JOBS);
  private AutoCloseable storeSubscription;
  private final Map<String, Pool> pools = new HashMap<>();
  private final Map<JobId, RunningJob> running = new ConcurrentHashMap<>();
  private final Map<JobId, List<CompletableFuture<Job>>> terminalWaiters = new ConcurrentHashMap<>();
  private final Semaphore wakeup = new Semaphore(0);
  private final AtomicBoolean stopping = new AtomicBoolean();
  private final Thread dispatcher;
  private Instant lastLeaseCheck = Instant.EPOCH;

  private JobEngine(EngineConfig config, JobStore store, TaskRegistry tasks) {
    this.config = config;
    this.store = store;
    this.tasks = tasks;
    config.pools().forEach((name, permits) -> pools.put(name, new Pool(name, permits)));
    this.dispatcher = Thread.ofVirtual().name("metopsis-dispatcher").unstarted(this::dispatchLoop);
  }

  /** Creates an engine and starts dispatching. Close it to stop. */
  public static JobEngine start(EngineConfig config, JobStore store, TaskRegistry tasks) {
    JobEngine engine = new JobEngine(Objects.requireNonNull(config), Objects.requireNonNull(store), Objects.requireNonNull(tasks));
    engine.events.start();
    engine.storeSubscription = store.subscribe(engine.events::onChange);
    engine.dispatcher.start();
    LOG.info("Job engine {} started with pools {}", config.workerId(), config.pools());
    return engine;
  }

  // ---- public API ------------------------------------------------------------------------------

  /**
   * Submits a graph. Jobs without pending dependencies are queued immediately.
   *
   * @return snapshots of the created jobs, in the graph's topological order, taken right after
   *     submission; dispatching runs concurrently, so a root job may already be RUNNING
   * @throws IllegalArgumentException for an unknown pool or a payload without handler
   */
  public List<Job> submit(JobGraph graph) {
    requireRunning();
    Instant now = now();
    Map<String, JobId> ids = new HashMap<>();
    graph.nodes().forEach(n -> ids.put(n.key(), JobId.random()));
    List<Job> jobs = new ArrayList<>();
    for (JobGraph.Node node : graph.nodes()) {
      validate(node.spec());
      Set<JobId> deps = new java.util.HashSet<>(node.external());
      node.dependsOn().forEach(key -> deps.add(ids.get(key)));
      jobs.add(Job.create(ids.get(node.key()), graph.group(), node.spec(), deps, now));
    }
    store.insertAll(jobs);
    // dependencies on earlier jobs may already be settled
    jobs.stream().filter(j -> j.status() == JobStatus.WAITING).forEach(j -> reevaluate(j.id()));
    wake();
    return jobs.stream().map(j -> store.find(j.id()).orElse(j)).toList();
  }

  public Job submit(JobSpec spec) {
    return submit(JobGraph.single(spec)).getFirst();
  }

  /**
   * Submits a copy of a finished job's spec as a new job in the same group (a manual retry, with
   * a fresh attempt budget). The copy has no dependencies: they were satisfied when the original
   * ran, or, for a skipped job, the failed dependency should be resubmitted first.
   *
   * @throws IllegalArgumentException if the job does not exist
   * @throws IllegalStateException if the job has not finished yet
   */
  public Job resubmit(JobId id) {
    Job original = store.find(id).orElseThrow(() -> new IllegalArgumentException("Unknown job " + id));
    if (!original.status().isTerminal()) {
      throw new IllegalStateException("Job " + id + " is " + original.status() + "; only finished jobs can be resubmitted");
    }
    JobGraph graph =
        original.group()
            .map(g -> JobGraph.builder(g).add(original.spec().name(), original.spec()).build())
            .orElseGet(() -> JobGraph.single(original.spec()));
    return submit(graph).getFirst();
  }

  public Optional<Job> find(JobId id) {
    return store.find(id);
  }

  public List<Job> query(JobQuery query) {
    return store.query(query);
  }

  /**
   * Cancels a job. Waiting and queued jobs are cancelled at once; a running job is interrupted
   * (FFmpeg is stopped gracefully) and becomes CANCELLED when its task returns. Dependents are
   * skipped.
   *
   * @return false if the job does not exist or has already finished
   */
  public boolean cancel(JobId id) {
    Instant now = now();
    Optional<Job> updated =
        update(id, j -> switch (j.status()) {
          case WAITING, QUEUED -> Optional.of(j.cancel(now, "cancelled"));
          case RUNNING -> j.cancelRequested() ? Optional.of(j) : Optional.of(j.requestCancel(now));
          default -> Optional.empty();
        });
    if (updated.isEmpty()) {
      return false;
    }
    Job job = updated.get();
    if (job.status() == JobStatus.CANCELLED) {
      reevaluateDependents(job.id());
    } else {
      RunningJob local = running.get(id);
      if (local != null) {
        local.stop(StopReason.CANCEL);
      }
      // a remote owner notices the flag at its next heartbeat
    }
    return true;
  }

  /** Cancels every unfinished job of a group; returns how many were cancelled or flagged. */
  public int cancelGroup(String group) {
    return (int) store.query(JobQuery.active().withGroup(group).withLimit(Integer.MAX_VALUE)).stream()
        .filter(j -> cancel(j.id()))
        .count();
  }

  /**
   * The job's log tail on this worker, lines with a sequence greater than {@code after} (0 for
   * all). Bounded: old lines and old jobs are dropped.
   */
  public List<JobLogLine> log(JobId id, long after) {
    return logs.after(id, after);
  }

  public void addListener(JobEventListener listener) {
    events.add(listener);
  }

  public void removeListener(JobEventListener listener) {
    events.remove(listener);
  }

  /** Completes with the job once it reaches a terminal status (on this engine's view). */
  public CompletableFuture<Job> whenTerminal(JobId id) {
    CompletableFuture<Job> future = new CompletableFuture<>();
    terminalWaiters.computeIfAbsent(id, k -> new CopyOnWriteArrayList<>()).add(future);
    store.find(id).filter(j -> j.status().isTerminal()).ifPresent(j -> completeWaiters(j));
    if (store.find(id).isEmpty()) {
      future.completeExceptionally(new IllegalArgumentException("Unknown job " + id));
    }
    return future;
  }

  /** Permits in use per pool on this worker. */
  public List<PoolUsage> pools() {
    return pools.values().stream()
        .map(p -> new PoolUsage(p.name, p.capacity, p.capacity - p.permits.availablePermits()))
        .sorted(Comparator.comparing(PoolUsage::name))
        .toList();
  }

  public EngineConfig config() {
    return config;
  }

  /** True until {@link #close()} begins. */
  public boolean isRunning() {
    return !stopping.get();
  }

  /**
   * Stops claiming, lets running jobs finish for up to {@link EngineConfig#shutdownGrace()}, then
   * interrupts the rest and hands them back to the queue (they do not lose an attempt).
   */
  @Override
  public void close() {
    if (!stopping.compareAndSet(false, true)) {
      return;
    }
    wake();
    join(dispatcher, Duration.ofSeconds(10));
    long deadline = System.nanoTime() + config.shutdownGrace().toNanos();
    for (RunningJob job : List.copyOf(running.values())) {
      long remaining = deadline - System.nanoTime();
      if (remaining > 0) {
        join(job.thread, Duration.ofNanos(remaining));
      }
    }
    List<RunningJob> unfinished = List.copyOf(running.values());
    if (!unfinished.isEmpty()) {
      LOG.info("Handing {} running job(s) back to the queue", unfinished.size());
      unfinished.forEach(j -> j.stop(StopReason.SHUTDOWN));
      unfinished.forEach(j -> join(j.thread, Duration.ofSeconds(60)));
    }
    try {
      storeSubscription.close();
    } catch (Exception e) {
      LOG.debug("Unsubscribing from the store failed", e);
    }
    events.close();
    LOG.info("Job engine {} stopped", config.workerId());
  }

  // ---- dispatching -----------------------------------------------------------------------------

  private void dispatchLoop() {
    while (!stopping.get()) {
      boolean claimed = false;
      try {
        for (Pool pool : pools.values()) {
          while (!stopping.get() && pool.permits.tryAcquire()) {
            Optional<Job> job =
                store.claim(new ClaimRequest(config.workerId(), Set.of(pool.name), now(), config.leaseDuration(), config.agingStep()));
            if (job.isEmpty()) {
              pool.permits.release();
              break;
            }
            launch(job.get(), pool);
            claimed = true;
          }
        }
        recoverExpiredLeases();
      } catch (RuntimeException e) {
        LOG.error("Dispatcher error; retrying after the poll interval", e);
      }
      if (!claimed) {
        try {
          wakeup.tryAcquire(config.pollInterval().toNanos(), TimeUnit.NANOSECONDS);
          wakeup.drainPermits();
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          return;
        }
      }
    }
  }

  private void launch(Job job, Pool pool) {
    RunningJob rj = new RunningJob(job, pool);
    running.put(job.id(), rj);
    LOG.debug("Starting {} '{}' (attempt {})", job.id(), job.spec().name(), job.attempt());
    rj.thread.start();
  }

  private void execute(RunningJob rj) {
    Job job = rj.job;
    Thread heartbeat = Thread.ofVirtual().name("metopsis-heartbeat-" + job.id()).start(() -> heartbeat(rj));
    Throwable failure = null;
    try {
      tasks.execute(job.spec().payload(), rj);
    } catch (Throwable t) {
      failure = t;
    } finally {
      rj.done.set(true);
      heartbeat.interrupt();
      Thread.interrupted(); // clear a late interrupt before touching the store
    }
    try {
      complete(rj, failure);
    } catch (RuntimeException e) {
      LOG.error("Could not record the outcome of job {}", job.id(), e);
    } finally {
      running.remove(job.id());
      rj.pool.permits.release();
      wake();
    }
  }

  private void heartbeat(RunningJob rj) {
    Duration interval = config.leaseDuration().dividedBy(3);
    Optional<Instant> deadline = rj.job.spec().timeout().map(t -> rj.job.startedAt().orElse(now()).plus(t));
    while (!rj.done.get()) {
      Duration sleep = interval;
      if (deadline.isPresent()) {
        Duration untilDeadline = Duration.between(now(), deadline.get());
        if (untilDeadline.isNegative() || untilDeadline.isZero()) {
          rj.stop(StopReason.TIMEOUT);
          return;
        }
        sleep = untilDeadline.compareTo(interval) < 0 ? untilDeadline : interval;
      }
      try {
        Thread.sleep(sleep);
      } catch (InterruptedException e) {
        return;
      }
      if (rj.done.get()) {
        return;
      }
      Instant now = now();
      Optional<Job> renewed = updateOwned(rj.job.id(), j -> j.renewLease(now, now.plus(config.leaseDuration())));
      if (renewed.isEmpty()) {
        LOG.warn("Lost ownership of job {}; stopping it", rj.job.id());
        rj.stop(StopReason.LOST_LEASE);
        return;
      }
      if (renewed.get().cancelRequested()) {
        rj.stop(StopReason.CANCEL);
      }
    }
  }

  private void complete(RunningJob rj, Throwable failure) {
    Job job = rj.job;
    Instant now = now();
    StopReason reason = rj.reason.get();
    if (reason == StopReason.LOST_LEASE) {
      return; // another worker owns the job now
    }
    if (reason == StopReason.CANCEL) {
      updateOwned(job.id(), j -> j.cancel(now, "cancelled")).ifPresent(j -> {
        reevaluateDependents(j.id());
      });
      return;
    }
    if (failure == null) {
      updateOwned(job.id(), j -> j.succeed(now)).ifPresent(j -> {
        LOG.debug("Job {} '{}' succeeded", j.id(), j.spec().name());
        reevaluateDependents(j.id());
      });
      return;
    }
    if (reason == StopReason.SHUTDOWN) {
      updateOwned(job.id(), j -> j.release(now));
      return;
    }
    String message =
        reason == StopReason.TIMEOUT
            ? "timed out after " + job.spec().timeout().map(Duration::toString).orElse("?")
            : describe(failure);
    recordFailure(job.id(), message, now, true);
  }

  /** A failed attempt: retry with backoff if attempts remain, otherwise fail and skip dependents. */
  private void recordFailure(JobId id, String message, Instant now, boolean owned) {
    Function<Job, Job> change =
        j -> j.hasAttemptsLeft()
            ? j.retry(now, message, now.plus(j.spec().retry().backoffBefore(j.attempt() + 1)))
            : j.fail(now, message);
    Optional<Job> result = owned ? updateOwned(id, change) : update(id, j -> j.status() == JobStatus.RUNNING ? Optional.of(change.apply(j)) : Optional.empty());
    result.ifPresent(j -> {
      if (j.status() == JobStatus.QUEUED) {
        LOG.info("Job {} '{}' attempt {} failed, retrying at {}: {}", j.id(), j.spec().name(), j.attempt(), j.notBefore().orElse(now), message);
      } else {
        LOG.warn("Job {} '{}' failed after {} attempt(s): {}", j.id(), j.spec().name(), j.attempt(), message);
        reevaluateDependents(j.id());
      }
    });
  }

  /** Jobs whose worker stopped renewing its lease (crash, network partition) are recovered. */
  private void recoverExpiredLeases() {
    Instant now = now();
    if (Duration.between(lastLeaseCheck, now).compareTo(config.leaseDuration().dividedBy(3)) < 0) {
      return;
    }
    lastLeaseCheck = now;
    for (Job job : store.expiredLeases(now)) {
      if (running.containsKey(job.id())) {
        continue;
      }
      LOG.warn("Lease of job {} held by {} expired; recovering", job.id(), job.worker().orElse("?"));
      recordFailure(job.id(), "worker " + job.worker().orElse("?") + " stopped responding", now, false);
    }
  }

  // ---- dependencies ----------------------------------------------------------------------------

  private void reevaluateDependents(JobId id) {
    store.dependentsOf(id).forEach(d -> reevaluate(d.id()));
  }

  /** Queues a waiting job whose dependencies all succeeded, or skips it if one never will. */
  private void reevaluate(JobId id) {
    Instant now = now();
    Optional<Job> changed =
        update(id, j -> {
          if (j.status() != JobStatus.WAITING) {
            return Optional.empty();
          }
          Optional<Job> blocker =
              j.dependsOn().stream()
                  .map(store::find)
                  .flatMap(Optional::stream)
                  .filter(d -> d.status().isTerminal() && d.status() != JobStatus.SUCCEEDED)
                  .findFirst();
          if (blocker.isPresent()) {
            Job b = blocker.get();
            return Optional.of(j.skip(now, "dependency '" + b.spec().name() + "' " + b.status().name().toLowerCase(java.util.Locale.ROOT)));
          }
          boolean ready =
              j.dependsOn().stream().map(store::find).allMatch(d -> d.map(x -> x.status() == JobStatus.SUCCEEDED).orElse(false));
          return ready ? Optional.of(j.queue(now)) : Optional.empty();
        });
    changed.ifPresent(j -> {
      if (j.status() == JobStatus.SKIPPED) {
        reevaluateDependents(j.id());
      } else {
        wake();
      }
    });
  }

  // ---- store helpers ---------------------------------------------------------------------------

  /** Read-modify-CAS loop; {@code change} returns empty to leave the job alone. */
  private Optional<Job> update(JobId id, Function<Job, Optional<Job>> change) {
    while (true) {
      Optional<Job> current = store.find(id);
      if (current.isEmpty()) {
        return Optional.empty();
      }
      Optional<Job> next = change.apply(current.get());
      if (next.isEmpty()) {
        return Optional.empty();
      }
      if (next.get() == current.get() || store.compareAndSet(current.get(), next.get())) {
        return next;
      }
    }
  }

  /** Like {@link #update} but only while this worker still owns the running job. */
  private Optional<Job> updateOwned(JobId id, Function<Job, Job> change) {
    return update(id, j ->
        j.status() == JobStatus.RUNNING && j.worker().equals(Optional.of(config.workerId()))
            ? Optional.of(change.apply(j))
            : Optional.empty());
  }

  // ---- misc ------------------------------------------------------------------------------------

  private void completeWaiters(Job job) {
    List<CompletableFuture<Job>> waiters = terminalWaiters.remove(job.id());
    if (waiters != null) {
      waiters.forEach(f -> f.complete(job));
    }
  }

  private void validate(JobSpec spec) {
    if (!pools.containsKey(spec.pool())) {
      throw new IllegalArgumentException("Unknown pool '" + spec.pool() + "' for job '" + spec.name() + "'; configured: " + pools.keySet());
    }
    if (!tasks.supports(spec.payload())) {
      throw new IllegalArgumentException("No handler registered for task type '" + spec.payload().type() + "'");
    }
  }

  private void requireRunning() {
    if (stopping.get()) {
      throw new IllegalStateException("Engine is shut down");
    }
  }

  private void wake() {
    wakeup.release();
  }

  private Instant now() {
    return config.clock().instant();
  }

  private static String describe(Throwable t) {
    if (t instanceof FFmpegExecutionException e) {
      return e.getMessage();
    }
    if (t instanceof InterruptedException) {
      return "interrupted";
    }
    String message = t.getMessage();
    return t.getClass().getSimpleName() + (message == null ? "" : ": " + message);
  }

  private static void join(Thread thread, Duration timeout) {
    try {
      thread.join(timeout);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private static final class Pool {
    final String name;
    final int capacity;
    final Semaphore permits;

    Pool(String name, int capacity) {
      this.name = name;
      this.capacity = capacity;
      this.permits = new Semaphore(capacity);
    }
  }

  /** A job running on this worker; also its {@link TaskContext}. */
  private final class RunningJob implements TaskContext {
    final Job job;
    final Pool pool;
    final Thread thread;
    final AtomicReference<StopReason> reason = new AtomicReference<>();
    final AtomicBoolean done = new AtomicBoolean();
    final AtomicLong lastProgressNanos = new AtomicLong(Long.MIN_VALUE / 2);

    RunningJob(Job job, Pool pool) {
      this.job = job;
      this.pool = pool;
      this.thread = Thread.ofVirtual().name("metopsis-job-" + job.id()).unstarted(() -> execute(this));
    }

    void stop(StopReason why) {
      if (reason.compareAndSet(null, why)) {
        LOG.debug("Stopping job {} ({})", job.id(), why);
        thread.interrupt();
      }
    }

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
      long nowNanos = System.nanoTime();
      long last = lastProgressNanos.get();
      boolean complete = progress.percent().isPresent() && progress.percent().getAsDouble() >= 100.0;
      if (!complete && nowNanos - last < config.progressInterval().toNanos()) {
        return;
      }
      if (!lastProgressNanos.compareAndSet(last, nowNanos)) {
        return;
      }
      Instant now = now();
      updateOwned(job.id(), j -> j.withProgress(now, progress));
    }

    @Override
    public void log(LogLevel level, String message) {
      logs.append(job.id(), job.attempt(), now(), level, message);
    }
  }
}
