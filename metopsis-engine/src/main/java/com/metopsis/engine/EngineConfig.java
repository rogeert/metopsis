package com.metopsis.engine;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;

/**
 * The settings an engine runs with; built by {@link JobEngine#builder()}.
 *
 * @param pools resource pools and their permits, e.g. {@code default=4, cpu=1, nvenc=3}. A pool caps
 *     how many jobs of that kind run at once: one x264 ladder already uses every core; consumer
 *     NVIDIA cards allow a handful of NVENC sessions
 * @param maxFinishedJobs how many finished jobs are kept in memory; beyond it the oldest finished
 *     ones are forgotten (never one an unfinished job depends on). Save them from a
 *     {@link JobListener} to keep a history
 * @param logLinesPerJob the length of each job's in-memory log tail
 * @param agingStep a queued job gains one priority point per step waited
 * @param progressInterval minimum interval between published progress updates per job
 * @param shutdownGrace how long {@link JobEngine#close()} lets running jobs finish before stopping
 *     them
 */
public record EngineConfig(
    Map<String, Integer> pools,
    int maxFinishedJobs,
    int logLinesPerJob,
    Duration agingStep,
    Duration progressInterval,
    Duration shutdownGrace,
    Clock clock) {

  public EngineConfig {
    pools = Map.copyOf(pools);
    if (pools.isEmpty()) {
      throw new IllegalArgumentException("At least one pool is required");
    }
    pools.forEach((name, permits) -> {
      if (permits < 1) {
        throw new IllegalArgumentException("Pool " + name + " needs at least one permit");
      }
    });
    if (maxFinishedJobs < 0) {
      throw new IllegalArgumentException("maxFinishedJobs must be >= 0");
    }
    if (logLinesPerJob < 1) {
      throw new IllegalArgumentException("logLinesPerJob must be >= 1");
    }
    Objects.requireNonNull(agingStep);
    Objects.requireNonNull(progressInterval);
    Objects.requireNonNull(shutdownGrace);
    Objects.requireNonNull(clock);
  }
}
