package com.metopsis.engine;

import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Engine settings.
 *
 * @param workerId identifies this engine in leases; unique per process
 * @param pools resource pools and their permits on this worker, e.g. {@code default=4, cpu=1,
 *     nvenc=3}. A pool caps how many jobs of that kind run at once here: one x264 ladder already
 *     uses every core; consumer NVIDIA cards allow a handful of NVENC sessions.
 * @param pollInterval how often the store is checked when nothing signalled new work (remote
 *     workers' changes, retry backoffs)
 * @param leaseDuration claim validity; renewed every third of it while the job runs
 * @param agingStep a queued job gains one priority point per step waited
 * @param progressInterval minimum interval between published progress updates per job
 * @param shutdownGrace how long {@link JobEngine#close()} lets running jobs finish before handing
 *     them back to the queue
 */
public record EngineConfig(
    String workerId,
    Map<String, Integer> pools,
    Duration pollInterval,
    Duration leaseDuration,
    Duration agingStep,
    Duration progressInterval,
    Duration shutdownGrace,
    Clock clock) {

  public EngineConfig {
    Objects.requireNonNull(workerId);
    pools = Map.copyOf(pools);
    if (pools.isEmpty()) {
      throw new IllegalArgumentException("At least one pool is required");
    }
    pools.forEach((name, permits) -> {
      if (permits < 1) {
        throw new IllegalArgumentException("Pool " + name + " needs at least one permit");
      }
    });
    Objects.requireNonNull(pollInterval);
    Objects.requireNonNull(leaseDuration);
    Objects.requireNonNull(agingStep);
    Objects.requireNonNull(progressInterval);
    Objects.requireNonNull(shutdownGrace);
    Objects.requireNonNull(clock);
  }

  /**
   * {@code default} pool with half the cores, a {@code cpu} pool of one (software video encodes),
   * 1 s polling, 30 s leases, one priority point per minute waited, 4 progress updates per second,
   * 30 s shutdown grace, a clock ticking in microseconds.
   */
  public static EngineConfig defaults() {
    int cores = Runtime.getRuntime().availableProcessors();
    return new EngineConfig(
        defaultWorkerId(),
        Map.of(JobSpec.DEFAULT_POOL, Math.max(1, cores / 2), "cpu", 1),
        Duration.ofSeconds(1),
        Duration.ofSeconds(30),
        Duration.ofMinutes(1),
        Duration.ofMillis(250),
        Duration.ofSeconds(30),
        // microseconds: what timestamptz stores, so a job reads back equal to what was written
        Clock.tick(Clock.systemUTC(), Duration.ofNanos(1_000)));
  }

  public EngineConfig withWorkerId(String value) {
    return new EngineConfig(value, pools, pollInterval, leaseDuration, agingStep, progressInterval, shutdownGrace, clock);
  }

  /** Adds or resizes a pool. */
  public EngineConfig withPool(String name, int permits) {
    Map<String, Integer> copy = new HashMap<>(pools);
    copy.put(name, permits);
    return new EngineConfig(workerId, copy, pollInterval, leaseDuration, agingStep, progressInterval, shutdownGrace, clock);
  }

  public EngineConfig withPollInterval(Duration value) {
    return new EngineConfig(workerId, pools, value, leaseDuration, agingStep, progressInterval, shutdownGrace, clock);
  }

  public EngineConfig withLeaseDuration(Duration value) {
    return new EngineConfig(workerId, pools, pollInterval, value, agingStep, progressInterval, shutdownGrace, clock);
  }

  public EngineConfig withAgingStep(Duration value) {
    return new EngineConfig(workerId, pools, pollInterval, leaseDuration, value, progressInterval, shutdownGrace, clock);
  }

  public EngineConfig withProgressInterval(Duration value) {
    return new EngineConfig(workerId, pools, pollInterval, leaseDuration, agingStep, value, shutdownGrace, clock);
  }

  public EngineConfig withShutdownGrace(Duration value) {
    return new EngineConfig(workerId, pools, pollInterval, leaseDuration, agingStep, progressInterval, value, clock);
  }

  public EngineConfig withClock(Clock value) {
    return new EngineConfig(workerId, pools, pollInterval, leaseDuration, agingStep, progressInterval, shutdownGrace, value);
  }

  private static String defaultWorkerId() {
    String host =
        Optional.ofNullable(System.getenv("HOSTNAME"))
            .or(() -> Optional.ofNullable(System.getenv("COMPUTERNAME")))
            .orElse("worker");
    return host + "-" + ProcessHandle.current().pid() + "-" + Long.toHexString(System.nanoTime() & 0xffff);
  }
}
